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

import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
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
import java.util.function.Function;

class AsyncApiMessageCollector {

  private static final long CLOSE_TIMEOUT_SECONDS = 5;

  private final AsyncApiSubscribeExecutor.SubscribeConfig config;
  private final WorkflowContext workflowContext;
  private final TaskContext taskContext;
  private final WorkflowModelFactory modelFactory;
  private final ExecutorService executorService;
  private final WorkflowModelCollection collected;
  private final CompletableFuture<WorkflowModel> result = new CompletableFuture<>();
  private final Object collectedLock = new Object();
  private boolean finished;
  private CompletableFuture<Boolean> queue = CompletableFuture.completedFuture(true);

  AsyncApiMessageCollector(
      AsyncApiSubscribeExecutor.SubscribeConfig config,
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
    config
        .timeout()
        .map(resolver -> resolver.apply(workflowContext, taskContext, input))
        .ifPresent(this::finishAfter);
    AsyncApiSubscriptionHandle handle = provider.subscribe(channelInfo, this::onMessage);
    taskContext.addCancelable(result);
    handle
        .closed()
        .whenComplete((__, ex) -> {
          if (ex != null) {
            fail(ex);
          } else {
            finishAfterPendingMessages();
          }
        });
    // The next task may subscribe to the same channel, so it must not start before this
    // subscription is closed
    return result
        .handle((__, ex) -> close(handle))
        .thenCompose(Function.identity())
        .exceptionally(ex -> null)
        .thenComposeAsync(__ -> result, executorService);
  }

  private static CompletableFuture<Void> close(AsyncApiSubscriptionHandle handle) {
    handle.unsubscribe();
    return handle.closed().copy().completeOnTimeout(null, CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
  }

  private synchronized CompletableFuture<Boolean> onMessage(AsyncApiInboundMessage message) {
    CompletableFuture<Boolean> accepted =
        queue.thenComposeAsync(__ -> process(message), executorService);
    queue = accepted;
    accepted.whenComplete((__, ex) -> {
      if (ex != null) {
        fail(ex);
      }
    });
    return accepted.copy();
  }

  private synchronized void finishAfterPendingMessages() {
    queue.thenRun(this::finish);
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
    if (!config.filter().map(f -> f.test(workflowContext, taskContext, model)).orElse(true)) {
      return CompletableFuture.completedFuture(true);
    }
    TaskContext iteration = iterationContext();
    return iterate(iteration, model)
        .thenApply(item -> add(iteration, item))
        .whenComplete((__, ___) -> iteration.clear());
  }

  // An iteration may still be running after the task is completed, so it must not alter its context
  private TaskContext iterationContext() {
    TaskContext iteration =
        new TaskContext(
            taskContext.input(),
            taskContext.position(),
            Optional.of(taskContext),
            taskContext.taskName(),
            taskContext.task());
    AuthorizationDescriptor authorization = taskContext.authorization();
    if (authorization != null) {
      iteration.authorization(authorization.scheme(), authorization.parameter());
    }
    return iteration;
  }

  private CompletableFuture<WorkflowModel> iterate(TaskContext iteration, WorkflowModel message) {
    ForeachConfig foreach = config.foreach();
    return foreach
        .executor()
        .map(executor -> {
          iteration.variables().put(foreach.item(), message);
          iteration.variables().put(foreach.at(), collected.size());
          return TaskExecutorHelper.processTaskList(
              executor, workflowContext, Optional.of(iteration), message);
        })
        .orElseGet(() -> CompletableFuture.completedFuture(message));
  }

  private boolean add(TaskContext iteration, WorkflowModel message) {
    synchronized (collectedLock) {
      if (isFinished()) {
        return false;
      }
      // Exports to the workflow context, which must not happen once the task is completed
      collected.add(config.foreach().itemProcessor().process(workflowContext, iteration, message));
      if (config.policy().isSatisfied(workflowContext, iteration, collected)) {
        finish();
      }
      return true;
    }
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
