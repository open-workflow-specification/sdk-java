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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyUnion;
import cloud.openworkflow.sdk.api.types.AsyncApiServer;
import cloud.openworkflow.sdk.api.types.ExternalResource;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.impl.executors.CallableTask;
import cloud.openworkflow.sdk.impl.executors.TaskExecutor;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

class AsyncAPIExecutor implements CallableTask {

  record PublishConfig(
      WorkflowValueResolver<Map<String, Object>> payloadResolver,
      WorkflowValueResolver<Map<String, Object>> headersResolver) {}

  record SubscribeConfig(
      Optional<WorkflowPredicate> filterPredicate,
      AsyncApiMessageConsumptionPolicyUnion consumePolicy,
      Optional<WorkflowValueResolver<Duration>> consumeTimeout,
      Optional<WorkflowPredicate> whilePredicate,
      Optional<WorkflowPredicate> untilPredicate,
      TaskExecutor<?> foreachExecutor,
      String foreachItem,
      String foreachAt,
      ForeachItemProcessor itemProcessor) {}

  private static final String NO_HTTP_METHOD = "";

  private final ExternalResource document;
  private final String operationName;
  private final String channelName;
  private final AsyncApiServer serverConfig;
  private final AsyncApiProtocol protocolConfig;
  private final Optional<WorkflowAuthProvider> authProvider;
  private final PublishConfig publishConfig;
  private final SubscribeConfig subscribeConfig;

  AsyncAPIExecutor(
      ExternalResource document,
      String operationName,
      String channelName,
      AsyncApiServer serverConfig,
      AsyncApiProtocol protocolConfig,
      Optional<WorkflowAuthProvider> authProvider,
      PublishConfig publishConfig,
      SubscribeConfig subscribeConfig) {
    this.document = document;
    this.operationName = operationName;
    this.channelName = channelName;
    this.serverConfig = serverConfig;
    this.protocolConfig = protocolConfig;
    this.authProvider = authProvider;
    this.publishConfig = publishConfig;
    this.subscribeConfig = subscribeConfig;
  }

  @Override
  public CompletableFuture<WorkflowModel> apply(
      WorkflowContext workflowContext, TaskContext taskContext, WorkflowModel input) {
    return workflowContext
        .definition()
        .resourceLoader()
        .load(document, AsyncAPIReader::read, workflowContext, taskContext, input)
        .thenCompose(asyncApi -> resolveChannelInfo(asyncApi, workflowContext, taskContext))
        .thenCompose(channelInfo -> {
          AsyncApiChannelProvider provider =
              lookupProvider(channelInfo.protocol(), workflowContext, taskContext);
          if (publishConfig != null) {
            return doPublish(provider, channelInfo, workflowContext, taskContext, input);
          } else {
            return doSubscribe(provider, channelInfo, workflowContext, taskContext, input);
          }
        });
  }

  private CompletableFuture<AsyncApiChannelInfo> resolveChannelInfo(
      UnifiedAsyncAPI asyncApi, WorkflowContext workflowContext, TaskContext taskContext) {
    UnifiedAsyncAPI.Server server = resolveServer(asyncApi);
    ResolvedChannel resolvedChannel = resolveChannel(asyncApi);
    String url = substituteVariables(server.effectiveUrl(), server);
    URI serverUri = URI.create(url.contains("://") ? url : server.protocol() + "://" + url);

    ServerProtocol protocol = ServerProtocol.from(server.protocol());
    AsyncApiBindings bindings =
        new AsyncApiBindingsReader(asyncApi.components())
            .read(server, resolvedChannel.channel(), resolvedChannel.operation());

    return authorize(serverUri, workflowContext, taskContext)
        .thenApply(authorization ->
            new AsyncApiChannelInfo(
                serverUri,
                resolvedChannel.address(),
                operationName != null ? operationName : channelName,
                protocol.type(),
                protocol.secure(),
                authorization,
                bindings));
  }

  private CompletableFuture<Optional<AuthorizationDescriptor>> authorize(
      URI serverUri, WorkflowContext workflowContext, TaskContext taskContext) {
    if (authProvider.isEmpty()) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    WorkflowAuthProvider auth = authProvider.get();
    return auth.content(workflowContext, taskContext, serverUri, NO_HTTP_METHOD)
        .thenApply(parameter -> {
          taskContext.authorization(auth.scheme(), parameter);
          return Optional.of(taskContext.authorization());
        });
  }

  private UnifiedAsyncAPI.Server resolveServer(UnifiedAsyncAPI asyncApi) {
    if (asyncApi.servers() == null || asyncApi.servers().isEmpty()) {
      throw new IllegalArgumentException("AsyncAPI document has no servers defined");
    }
    if (serverConfig != null && serverConfig.getName() != null) {
      UnifiedAsyncAPI.Server server = asyncApi.servers().get(serverConfig.getName());
      if (server != null) {
        return server;
      }
      throw new IllegalArgumentException(
          "Server '" + serverConfig.getName() + "' not found in AsyncAPI document");
    }
    if (protocolConfig != null) {
      String proto = protocolConfig.value();
      return asyncApi.servers().values().stream()
          .filter(s -> proto.equals(s.protocol()))
          .findFirst()
          .orElseThrow(() ->
              new IllegalArgumentException(
                  "No server with protocol '" + proto + "' in AsyncAPI document"));
    }
    return asyncApi.servers().values().iterator().next();
  }

  private record ResolvedChannel(
      String address, UnifiedAsyncAPI.Channel channel, UnifiedAsyncAPI.Operation operation) {}

  private ResolvedChannel resolveChannel(UnifiedAsyncAPI asyncApi) {
    UnifiedAsyncAPI.Operation operation =
        operationName != null && asyncApi.isV3() && asyncApi.operations() != null
            ? asyncApi.operations().get(operationName)
            : null;
    String name =
        channelName == null && operation != null && operation.channel() != null
            ? operation.channel().channelName()
            : channelName;
    if (name == null) {
      throw new IllegalArgumentException(
          "Cannot resolve channel: provide 'channel' (v2) or 'operation' (v3)");
    }
    UnifiedAsyncAPI.Channel channel =
        asyncApi.channels() != null ? asyncApi.channels().get(name) : null;
    if (channel == null) {
      return new ResolvedChannel(name, null, operation);
    }
    if (operation == null) {
      operation = publishConfig != null ? channel.publish() : channel.subscribe();
    }
    return new ResolvedChannel(
        channel.address() != null ? channel.address() : name, channel, operation);
  }

  private String substituteVariables(String url, UnifiedAsyncAPI.Server docServer) {
    if (serverConfig != null
        && serverConfig.getVariables() != null
        && serverConfig.getVariables().getAdditionalProperties() != null) {
      for (Map.Entry<String, Object> entry :
          serverConfig.getVariables().getAdditionalProperties().entrySet()) {
        url = url.replace("{" + entry.getKey() + "}", entry.getValue().toString());
      }
    }
    if (docServer.variables() != null) {
      for (Map.Entry<String, UnifiedAsyncAPI.ServerVariable> entry :
          docServer.variables().entrySet()) {
        if (entry.getValue().defaultValue() != null) {
          url = url.replace("{" + entry.getKey() + "}", entry.getValue().defaultValue());
        }
      }
    }
    return url;
  }

  private CompletableFuture<WorkflowModel> doPublish(
      AsyncApiChannelProvider provider,
      AsyncApiChannelInfo channelInfo,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel input) {
    Map<String, Object> payload =
        publishConfig.payloadResolver() != null
            ? publishConfig.payloadResolver().apply(workflowContext, taskContext, input)
            : Collections.emptyMap();
    Map<String, Object> headers =
        publishConfig.headersResolver() != null
            ? publishConfig.headersResolver().apply(workflowContext, taskContext, input)
            : Collections.emptyMap();
    return provider.publish(channelInfo, payload, headers).thenApply(v -> input);
  }

  private CompletableFuture<WorkflowModel> doSubscribe(
      AsyncApiChannelProvider provider,
      AsyncApiChannelInfo channelInfo,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel input) {
    return new AsyncApiMessageCollector(subscribeConfig, workflowContext, taskContext)
        .collect(provider, channelInfo, input);
  }

  private AsyncApiChannelProvider lookupProvider(
      AsyncApiProtocol protocol, WorkflowContext workflowContext, TaskContext taskContext) {
    AsyncApiChannelProvider provider = lookupProvider(workflowContext, taskContext);
    if (!provider.supports(protocol)) {
      throw new IllegalStateException(
          "The registered AsyncApiChannelProvider does not support protocol '" + protocol + "'");
    }
    return provider;
  }

  private AsyncApiChannelProvider lookupProvider(
      WorkflowContext workflowContext, TaskContext taskContext) {
    return workflowContext
        .definition()
        .application()
        .<AsyncApiChannelProvider>additionalObject(
            AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER, workflowContext, taskContext)
        .orElseThrow(() ->
            new IllegalStateException(
                "Missing AsyncApiChannelProvider. Register one via"
                    + " WorkflowApplication.builder().withAdditionalObject(\""
                    + AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER
                    + "\", provider)"));
  }
}
