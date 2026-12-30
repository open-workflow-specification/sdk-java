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
import cloud.openworkflow.sdk.api.types.AsyncApiOutboundMessage;
import cloud.openworkflow.sdk.api.types.AsyncApiSubscription;
import cloud.openworkflow.sdk.api.types.CallAsyncAPI;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.WorkflowUtils;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.impl.executors.CallableTaskBuilder;
import cloud.openworkflow.sdk.impl.executors.CallableTaskFactory;
import java.util.Map;
import java.util.Optional;

public class AsyncApiExecutorBuilder implements CallableTaskBuilder<CallAsyncAPI> {

  private static final String DIGEST_SCHEME = "Digest";

  @Override
  public boolean accept(Class<? extends TaskBase> clazz) {
    return CallAsyncAPI.class.equals(clazz);
  }

  @Override
  public CallableTaskFactory init(
      CallAsyncAPI task, WorkflowDefinition definition, WorkflowMutablePosition position) {
    AsyncApiArguments args = task.getWith();

    if ((args.getMessage() == null) == (args.getSubscription() == null)) {
      throw new IllegalArgumentException(
          "AsyncAPI call requires either 'message' or 'subscription', but not both");
    }

    WorkflowApplication application = definition.application();

    WorkflowAuthProvider authProvider =
        args.getAuthentication() != null
            ? application
                .authProviderFactory()
                .authFromPolicy(definition, args.getAuthentication())
                .orElse(null)
            : null;
    checkSupported(authProvider);

    if (args.getMessage() != null) {
      AsyncApiOutboundMessage message = args.getMessage();
      WorkflowValueResolver<Map<String, Object>> payloadResolver =
          mapResolver(
              application,
              message.getPayload() != null ? message.getPayload().getAdditionalProperties() : null);
      WorkflowValueResolver<Map<String, Object>> headersResolver =
          mapResolver(
              application,
              message.getHeaders() != null ? message.getHeaders().getAdditionalProperties() : null);
      return () ->
          new AsyncApiPublishExecutor(args, authProvider, payloadResolver, headersResolver);
    }

    AsyncApiSubscribeExecutor.SubscribeConfig subscribeConfig =
        buildSubscribeConfig(application, args.getSubscription(), position, definition);
    return () -> new AsyncApiSubscribeExecutor(args, authProvider, subscribeConfig);
  }

  // Digest needs an HTTP challenge, which messaging protocols do not provide
  private static void checkSupported(WorkflowAuthProvider authProvider) {
    if (authProvider != null && DIGEST_SCHEME.equalsIgnoreCase(authProvider.scheme())) {
      throw new UnsupportedOperationException(
          "Digest authentication is not supported by AsyncAPI calls");
    }
  }

  private static WorkflowValueResolver<Map<String, Object>> mapResolver(
      WorkflowApplication application, Map<String, Object> properties) {
    return properties != null
        ? WorkflowUtils.buildMapResolver(application, properties)
        : (workflowContext, taskContext, input) -> Map.of();
  }

  private static AsyncApiSubscribeExecutor.SubscribeConfig buildSubscribeConfig(
      WorkflowApplication application,
      AsyncApiSubscription subscription,
      WorkflowMutablePosition position,
      WorkflowDefinition definition) {
    return new AsyncApiSubscribeExecutor.SubscribeConfig(
        Optional.ofNullable(subscription.getFilter())
            .map(filter -> WorkflowUtils.buildPredicate(application, filter)),
        ConsumptionPolicy.from(application, subscription.getConsume()),
        Optional.ofNullable(subscription.getConsume().get().getFor())
            .map(timeout -> WorkflowUtils.fromTimeoutAfter(application, timeout)),
        ForeachConfig.from(definition, position, subscription.getForeach()));
  }
}
