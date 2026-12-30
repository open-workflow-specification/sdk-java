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

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * A message received from a channel.
 *
 * @param payload the content of the message. {@code null} is replaced by an empty map
 * @param headers the headers of the message, copied into an unmodifiable map. {@code null} is
 *     replaced by an empty map
 * @param correlationId the identifier that relates this message to others, if any
 */
public record AsyncApiInboundMessage(
    Object payload, Map<String, Object> headers, Optional<String> correlationId) {

  public AsyncApiInboundMessage {
    payload = payload != null ? payload : Collections.emptyMap();
    headers = ImmutableCopies.copyOrEmpty(headers);
    correlationId = correlationId == null ? Optional.empty() : correlationId;
  }
}
