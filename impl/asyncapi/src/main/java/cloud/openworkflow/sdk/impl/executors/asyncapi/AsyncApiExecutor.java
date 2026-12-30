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
import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.api.types.AsyncApiServer;
import cloud.openworkflow.sdk.api.types.ExternalResource;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.impl.executors.CallableTask;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

abstract class AsyncApiExecutor implements CallableTask {

  private static final String NO_HTTP_METHOD = "";

  private final ExternalResource document;
  private final String operationName;
  private final String channelName;
  private final AsyncApiServer serverConfig;
  private final AsyncApiProtocol protocolConfig;
  private final WorkflowAuthProvider authProvider;

  protected AsyncApiExecutor(AsyncApiArguments arguments, WorkflowAuthProvider authProvider) {
    this.document = arguments.getDocument();
    this.operationName = arguments.getOperation();
    this.channelName = arguments.getChannel();
    this.serverConfig = arguments.getServer();
    this.protocolConfig = arguments.getProtocol();
    this.authProvider = authProvider;
  }

  protected abstract UnifiedAsyncApi.Operation channelOperation(UnifiedAsyncApi.Channel channel);

  protected abstract CompletableFuture<WorkflowModel> execute(
      AsyncApiChannelProvider provider,
      AsyncApiChannelInfo channelInfo,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel input);

  @Override
  public CompletableFuture<WorkflowModel> apply(
      WorkflowContext workflowContext, TaskContext taskContext, WorkflowModel input) {
    return workflowContext
        .definition()
        .resourceLoader()
        .load(document, AsyncApiReader::read, workflowContext, taskContext, input)
        .thenCompose(asyncapi -> resolveChannelInfo(asyncapi, workflowContext, taskContext))
        .thenCompose(channelInfo ->
            execute(
                lookupProvider(channelInfo.protocol(), workflowContext, taskContext),
                channelInfo,
                workflowContext,
                taskContext,
                input));
  }

  private CompletableFuture<AsyncApiChannelInfo> resolveChannelInfo(
      UnifiedAsyncApi asyncApi, WorkflowContext workflowContext, TaskContext taskContext) {
    UnifiedAsyncApi.Server server = resolveServer(asyncApi);
    ResolvedChannel resolvedChannel = resolveChannel(asyncApi);
    String url = substituteVariables(server.effectiveUrl(), server);
    AsyncApiProtocol protocol = parseProtocol(server.protocol());
    URI serverUri = URI.create(url.contains("://") ? url : protocol.value() + "://" + url);

    AsyncApiBindings bindings =
        new AsyncApiBindingsReader(asyncApi.components())
            .read(server, resolvedChannel.channel(), resolvedChannel.operation());

    return authorize(serverUri, workflowContext, taskContext)
        .thenApply(authorization ->
            new AsyncApiChannelInfo(
                serverUri,
                resolvedChannel.address(),
                operationName != null ? operationName : channelName,
                protocol,
                authorization,
                bindings));
  }

  private static AsyncApiProtocol parseProtocol(String protocol) {
    if (protocol == null) {
      throw new IllegalArgumentException("AsyncAPI server has no protocol defined");
    }
    try {
      return AsyncApiProtocol.fromValue(protocol.toLowerCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(
          "Unknown protocol '" + protocol + "' in AsyncAPI document", ex);
    }
  }

  private CompletableFuture<Optional<AuthorizationDescriptor>> authorize(
      URI serverUri, WorkflowContext workflowContext, TaskContext taskContext) {
    if (authProvider == null) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    return authProvider
        .content(workflowContext, taskContext, serverUri, NO_HTTP_METHOD)
        .thenApply(parameter -> {
          taskContext.authorization(authProvider.scheme(), parameter);
          return Optional.of(taskContext.authorization());
        });
  }

  private UnifiedAsyncApi.Server resolveServer(UnifiedAsyncApi asyncApi) {
    if (asyncApi.servers() == null || asyncApi.servers().isEmpty()) {
      throw new IllegalArgumentException("AsyncAPI document has no servers defined");
    }
    if (serverConfig != null && serverConfig.getName() != null) {
      return find("Server", serverConfig.getName(), asyncApi.servers());
    }
    if (protocolConfig != null) {
      String proto = protocolConfig.value();
      return asyncApi.servers().values().stream()
          .filter(s -> proto.equalsIgnoreCase(s.protocol()))
          .findFirst()
          .orElseThrow(() ->
              new IllegalArgumentException(
                  "No server with protocol '" + proto + "' in AsyncAPI document"));
    }
    return asyncApi.servers().values().iterator().next();
  }

  private record ResolvedChannel(
      String address, UnifiedAsyncApi.Channel channel, UnifiedAsyncApi.Operation operation) {}

  private ResolvedChannel resolveChannel(UnifiedAsyncApi asyncApi) {
    UnifiedAsyncApi.Operation operation =
        operationName != null && asyncApi.isV3()
            ? find("Operation", operationName, asyncApi.operations())
            : null;
    String name =
        channelName == null && operation != null && operation.channel() != null
            ? operation.channel().channelName()
            : channelName;
    if (name == null) {
      throw new IllegalArgumentException(
          operation != null
              ? "Operation '%s' has no channel in AsyncAPI document".formatted(operationName)
              : "Cannot resolve channel: provide 'channel' (v2) or 'operation' (v3)."
                  + " The AsyncAPI document version is "
                  + asyncApi.asyncapi());
    }
    UnifiedAsyncApi.Channel channel = find("Channel", name, asyncApi.channels());
    if (operation == null) {
      operation = channelOperation(channel);
    }
    return new ResolvedChannel(
        channel.address() != null ? channel.address() : name, channel, operation);
  }

  private static <T> T find(String type, String name, Map<String, T> candidates) {
    T found = candidates != null ? candidates.get(name) : null;
    if (found == null) {
      throw new IllegalArgumentException(
          "%s '%s' not found in AsyncAPI document. Available: %s"
              .formatted(type, name, candidates != null ? candidates.keySet() : Set.of()));
    }
    return found;
  }

  private String substituteVariables(String url, UnifiedAsyncApi.Server docServer) {
    if (serverConfig != null
        && serverConfig.getVariables() != null
        && serverConfig.getVariables().getAdditionalProperties() != null) {
      for (Map.Entry<String, Object> entry :
          serverConfig.getVariables().getAdditionalProperties().entrySet()) {
        if (entry.getValue() != null) {
          url = url.replace("{" + entry.getKey() + "}", entry.getValue().toString());
        }
      }
    }
    if (docServer.variables() != null) {
      for (Map.Entry<String, UnifiedAsyncApi.ServerVariable> entry :
          docServer.variables().entrySet()) {
        if (entry.getValue() != null && entry.getValue().defaultValue() != null) {
          url = url.replace("{" + entry.getKey() + "}", entry.getValue().defaultValue());
        }
      }
    }
    return url;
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
                    + "\", (workflow, task) -> provider)"));
  }
}
