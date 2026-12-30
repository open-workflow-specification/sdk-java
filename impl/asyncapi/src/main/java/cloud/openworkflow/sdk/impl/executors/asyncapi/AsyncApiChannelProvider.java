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
 *
 * <p>Implementations must be thread-safe. The same provider usually serves every workflow instance
 * of the application, so its methods are called concurrently from different threads.
 */
public interface AsyncApiChannelProvider extends AutoCloseable {
  String ASYNC_API_CHANNEL_PROVIDER = "asyncApiChannelProvider";

  /**
   * @param protocol the protocol of the server
   * @return whether this provider can communicate with servers using that protocol
   */
  boolean supports(AsyncApiProtocol protocol);

  /**
   * Publishes a message. It should not block the calling thread.
   *
   * <p>Every error is reported by the returned future, including the ones found before sending the
   * message, like an invalid configuration or a closed provider. Nothing is thrown to the caller.
   *
   * @param info the channel to publish to
   * @param payload the payload of the message, empty if the call does not define it
   * @param headers the headers of the message, empty if the call does not define them
   * @return a future completed when the message is sent, with the guarantees offered by the
   *     protocol. The task fails if it completes exceptionally
   */
  CompletableFuture<Void> publish(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers);

  /**
   * Starts receiving messages from a channel. It should not block until messages arrive.
   *
   * <p>The handler can be called from any thread, even before this method returns, and also
   * concurrently, see {@link AsyncApiMessageHandler}. Messages should only be acknowledged
   * according to the result of {@link AsyncApiMessageHandler#handle(AsyncApiInboundMessage)}.
   *
   * @param info the channel to subscribe to
   * @param handler receives the messages of the channel
   * @return the handle to end the subscription and to know when it is closed. Errors that happen
   *     once the subscription is started are reported by {@link
   *     AsyncApiSubscriptionHandle#closed()}
   * @throws RuntimeException if the subscription cannot be started, for example because of an
   *     invalid configuration or a closed provider
   */
  AsyncApiSubscriptionHandle subscribe(AsyncApiChannelInfo info, AsyncApiMessageHandler handler);

  /**
   * Ends the active subscriptions and releases the resources of the provider. The workflow
   * application does not call it: whoever creates the provider must close it, after closing the
   * application.
   */
  @Override
  default void close() {}
}
