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
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Communicates with the servers of one or more protocols. Use {@link AsyncApiChannelProviders} to
 * register several of them in the same application.
 */
public interface AsyncApiChannelProvider extends AutoCloseable {
  String ASYNC_API_CHANNEL_PROVIDER = "asyncApiChannelProvider";

  /**
   * @param protocol the protocol of the server, regardless of being its secure variant
   * @return whether this provider can communicate with servers using that protocol
   */
  boolean supports(AsyncApiProtocol protocol);

  CompletableFuture<Void> publish(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers);

  AsyncApiSubscriptionHandle subscribe(
      AsyncApiChannelInfo info, AsyncApiMessageHandler messageHandler);

  @Override
  default void close() {}
}
