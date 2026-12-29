/*
 * Copyright 2020-Present The Open Workflow Specification Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cloud.openworkflow.sdk.impl.executors.asyncapi;

import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyAmount;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowModelCollection;
import cloud.openworkflow.sdk.impl.WorkflowModelFactory;
import cloud.openworkflow.sdk.impl.executors.TaskExecutorHelper;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

class AsyncApiMessageCollector {

  private final AsyncAPIExecutor.SubscribeConfig config;
  private final WorkflowContext workflowContext;
  private final TaskContext taskContext;
  private final WorkflowModelFactory modelFactory;
  private final ExecutorService executorService;
  private final WorkflowModelCollection collected;
  private final CompletableFuture<WorkflowModel> result = new CompletableFuture<>();
  private final Object collectedLock = new Object();
  private boolean finished;
  private CompletableFuture<Boolean> lastMessage = CompletableFuture.completedFuture(true);

  AsyncApiMessageCollector(
      AsyncAPIExecutor.SubscribeConfig config,
      WorkflowContext workflowContext,
      TaskContext taskContext) {
    this.config = config;
    this.workflowContext = workflowContext;
    this.taskContext = taskContext;
    this.modelFactory = workflowContext.definition().application().modelFactory();
    this.executorService = workflowContext.definition().application().executorService();
    this.collected = modelFactory.createCollection();
  }

  CompletableFuture<WorkflowModel> collect(
      AsyncApiChannelProvider provider, AsyncApiChannelInfo channelInfo, WorkflowModel input) {
    AsyncApiSubscriptionHandle handle = provider.subscribe(channelInfo, this::onMessage);
    result.whenComplete((__, ex) -> handle.unsubscribe());
    workflowContext.instance().addCancelable(result);
    handle
        .closed()
        .whenComplete((__, ex) -> {
          if (ex != null) {
            fail(ex);
          } else {
            finishAfterPendingMessages();
          }
        });
    config
        .consumeTimeout()
        .map(resolver -> resolver.apply(workflowContext, taskContext, input))
        .ifPresent(this::finishAfter);
    return result;
  }

  private synchronized CompletableFuture<Boolean> onMessage(AsyncApiInboundMessage message) {
    CompletableFuture<Boolean> accepted = lastMessage.thenCompose(__ -> process(message));
    lastMessage = accepted;
    accepted.whenComplete((__, ex) -> {
      if (ex != null) {
        fail(ex);
      }
    });
    return accepted.copy();
  }

  private synchronized void finishAfterPendingMessages() {
    lastMessage.thenRun(this::finish);
  }

  private void finishAfter(Duration duration) {
    CompletableFuture<Void> timer =
        new CompletableFuture<Void>()
            .completeOnTimeout(null, duration.toMillis(), TimeUnit.MILLISECONDS);
    timer.thenRun(this::finish);
    result.whenComplete((__, ex) -> timer.cancel(false));
  }

  private CompletableFuture<Boolean> process(AsyncApiInboundMessage message) {
    if (isFinished()) {
      return CompletableFuture.completedFuture(false);
    }
    WorkflowModel model = toWorkflowModel(message);
    if (!config
        .filterPredicate()
        .map(f -> f.test(workflowContext, taskContext, model))
        .orElse(true)) {
      return CompletableFuture.completedFuture(true);
    }
    return iterate(model).thenApply(this::add);
  }

  private CompletableFuture<WorkflowModel> iterate(WorkflowModel message) {
    if (config.foreachExecutor() == null) {
      return CompletableFuture.completedFuture(message);
    }
    taskContext.variables().put(config.foreachItem(), message);
    taskContext.variables().put(config.foreachAt(), collected.size());
    return TaskExecutorHelper.processTaskList(
        config.foreachExecutor(), workflowContext, Optional.of(taskContext), message);
  }

  private boolean add(WorkflowModel message) {
    synchronized (collectedLock) {
      if (isFinished()) {
        return false;
      }
      collected.add(config.itemProcessor().process(workflowContext, taskContext, message));
      if (isPolicySatisfied()) {
        finish();
      }
      return true;
    }
  }

  private boolean isPolicySatisfied() {
    AsyncApiMessageConsumptionPolicyAmount amount =
        config.consumePolicy().getAsyncApiMessageConsumptionPolicyAmount();
    if (amount != null) {
      return collected.size() >= amount.getAmount();
    }
    return config
        .whilePredicate()
        .map(w -> !w.test(workflowContext, taskContext, collected))
        .or(() -> config.untilPredicate().map(u -> u.test(workflowContext, taskContext, collected)))
        .orElse(false);
  }

  private boolean isFinished() {
    synchronized (collectedLock) {
      return finished || result.isDone();
    }
  }

  // Completed on the executor so the rest of the workflow never runs while holding a lock
  private void finish() {
    synchronized (collectedLock) {
      finished = true;
    }
    result.completeAsync(() -> collected, executorService);
  }

  private void fail(Throwable ex) {
    Throwable cause =
        ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
    synchronized (collectedLock) {
      if (finished) {
        return;
      }
      finished = true;
    }
    executorService.execute(() -> result.completeExceptionally(cause));
  }

  private WorkflowModel toWorkflowModel(AsyncApiInboundMessage message) {
    Map<String, Object> map = new HashMap<>();
    map.put("payload", message.payload());
    map.put("headers", message.headers());
    message.correlationId().ifPresent(id -> map.put("correlationId", id));
    return modelFactory.from(map);
  }
}
