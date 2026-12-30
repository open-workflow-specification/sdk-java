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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

class AsyncApiSubscribeExecutor extends AsyncApiExecutor {

  record SubscribeConfig(
      Optional<WorkflowPredicate> filter,
      ConsumptionPolicy policy,
      Optional<WorkflowValueResolver<Duration>> timeout,
      ForeachConfig foreach) {}

  private final SubscribeConfig config;

  AsyncApiSubscribeExecutor(
      AsyncApiArguments arguments, WorkflowAuthProvider authProvider, SubscribeConfig config) {
    super(arguments, authProvider);
    this.config = config;
  }

  @Override
  protected UnifiedAsyncApi.Operation channelOperation(UnifiedAsyncApi.Channel channel) {
    return channel.subscribe();
  }

  @Override
  protected CompletableFuture<WorkflowModel> execute(
      AsyncApiChannelProvider provider,
      AsyncApiChannelInfo channelInfo,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel input) {
    return new AsyncApiMessageCollector(config, workflowContext, taskContext)
        .collect(provider, channelInfo, input);
  }
}
