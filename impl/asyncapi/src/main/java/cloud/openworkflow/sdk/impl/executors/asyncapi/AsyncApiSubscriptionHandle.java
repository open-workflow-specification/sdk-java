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

/** Controls a subscription created by an {@link AsyncApiChannelProvider}. */
public interface AsyncApiSubscriptionHandle {

  /**
   * Requests the end of the subscription. It should not block until the subscription is closed, use
   * {@link #closed()} for that.
   *
   * <p>It must be idempotent and safe to call from any thread, including after the subscription is
   * closed. A message being handled at that moment may still be acknowledged.
   */
  void unsubscribe();

  /**
   * Returns a future completed when the subscription is over and its resources, like the connection
   * to the server, are released. No message is delivered after that. Every call must reflect the
   * same outcome.
   *
   * <p>It must always complete after {@link #unsubscribe()}, because the task does not finish until
   * then, or until a time limit is reached. It may also complete before:
   *
   * <ul>
   *   <li>normally, if there are no more messages to receive. The task completes with the messages
   *       consumed so far
   *   <li>exceptionally, if the subscription failed, for example because the connection was lost.
   *       The task fails with that error, unless it had already consumed all the messages it needed
   * </ul>
   *
   * @return the future completed when the subscription is closed
   */
  CompletableFuture<Void> closed();
}
