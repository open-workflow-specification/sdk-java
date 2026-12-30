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
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

class AsyncApiPublishExecutor extends AsyncApiExecutor {

  private final WorkflowValueResolver<Map<String, Object>> payloadResolver;
  private final WorkflowValueResolver<Map<String, Object>> headersResolver;

  AsyncApiPublishExecutor(
      AsyncApiArguments arguments,
      WorkflowAuthProvider authProvider,
      WorkflowValueResolver<Map<String, Object>> payloadResolver,
      WorkflowValueResolver<Map<String, Object>> headersResolver) {
    super(arguments, authProvider);
    this.payloadResolver = payloadResolver;
    this.headersResolver = headersResolver;
  }

  @Override
  protected UnifiedAsyncApi.Operation channelOperation(UnifiedAsyncApi.Channel channel) {
    return channel.publish();
  }

  @Override
  protected CompletableFuture<WorkflowModel> execute(
      AsyncApiChannelProvider provider,
      AsyncApiChannelInfo channelInfo,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel input) {
    return provider
        .publish(
            channelInfo,
            payloadResolver.apply(workflowContext, taskContext, input),
            headersResolver.apply(workflowContext, taskContext, input))
        .thenApply(__ -> input);
  }
}
