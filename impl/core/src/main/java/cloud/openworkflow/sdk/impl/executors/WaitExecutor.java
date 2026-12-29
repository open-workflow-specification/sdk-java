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
package cloud.openworkflow.sdk.impl.executors;

import cloud.openworkflow.sdk.api.types.WaitTask;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.WorkflowUtils;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class WaitExecutor extends RegularTaskExecutor<WaitTask> {

  private final WorkflowValueResolver<Duration> durationResolver;

  public static class WaitExecutorBuilder
      extends RegularTaskExecutorBuilder<WaitTask, WaitExecutor> {
    private WorkflowValueResolver<Duration> durationResolver;

    protected WaitExecutorBuilder(
        WorkflowMutablePosition position, WaitTask task, WorkflowDefinition definition) {
      super(position, task, definition);
      durationResolver = WorkflowUtils.fromTimeoutAfter(application, task.getWait());
    }

    @Override
    public WaitExecutor buildInstance() {
      return new WaitExecutor(this);
    }
  }

  protected WaitExecutor(WaitExecutorBuilder builder) {
    super(builder);
    this.durationResolver = builder.durationResolver;
  }

  @Override
  protected CompletableFuture<WorkflowModel> internalExecute(
      WorkflowContext workflow, TaskContext taskContext) {
    CompletableFuture<?> listenerFuture = workflow.instance().status(WorkflowStatus.WAITING);
    CompletableFuture<WorkflowModel> future = new CompletableFuture<>();
    ScheduledFuture<?> delayed =
        workflow
            .definition()
            .application()
            .scheduledExecutorService()
            .schedule(
                () ->
                    listenerFuture.whenComplete((__, ___) -> future.complete(taskContext.output())),
                durationResolver.apply(workflow, taskContext, taskContext.input()).toMillis(),
                TimeUnit.MILLISECONDS);
    taskContext.addCancelable(() -> {
      future.cancel(true);
      delayed.cancel(true);
    });
    return future;
  }
}
