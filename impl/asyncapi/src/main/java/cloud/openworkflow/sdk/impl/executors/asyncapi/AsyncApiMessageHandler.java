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

import java.util.concurrent.CompletableFuture;

/** Receives the messages delivered by an {@link AsyncApiChannelProvider}. */
@FunctionalInterface
public interface AsyncApiMessageHandler {

  /**
   * Handles a message. Messages are processed in the order they are delivered.
   *
   * @param message the message received from the channel
   * @return a future completed once the message is processed: {@code true} if it was consumed
   *     (including messages discarded by the subscription filter) and can be acknowledged, {@code
   *     false} if the subscription was already over and the message must not be acknowledged. It
   *     completes exceptionally if the processing failed
   */
  CompletableFuture<Boolean> handle(AsyncApiInboundMessage message);
}
