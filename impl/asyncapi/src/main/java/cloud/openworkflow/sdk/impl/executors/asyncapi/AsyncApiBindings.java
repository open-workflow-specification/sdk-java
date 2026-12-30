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
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Protocol specific information defined in the AsyncAPI document. Each map is indexed by protocol
 * name, and it is up to the {@link AsyncApiChannelProvider} to interpret the content of the
 * protocols it supports. References to the components of the document are already resolved. The
 * maps are unmodifiable copies of the given ones.
 *
 * @param server the bindings of the selected server
 * @param channel the bindings of the channel
 * @param operation the bindings of the operation
 * @param messages the bindings of each message the operation supports, indexed by message name
 */
public record AsyncApiBindings(
    Map<String, Object> server,
    Map<String, Object> channel,
    Map<String, Object> operation,
    Map<String, Map<String, Object>> messages) {

  public AsyncApiBindings {
    server = ImmutableCopies.copyOrEmpty(server);
    channel = ImmutableCopies.copyOrEmpty(channel);
    operation = ImmutableCopies.copyOrEmpty(operation);
    messages = copyMessages(messages);
  }

  private static Map<String, Map<String, Object>> copyMessages(
      Map<String, Map<String, Object>> messages) {
    if (messages == null) {
      return Map.of();
    }
    Map<String, Map<String, Object>> copy = new LinkedHashMap<>();
    messages.forEach((name, bindings) -> copy.put(name, ImmutableCopies.copyOrEmpty(bindings)));
    return Collections.unmodifiableMap(copy);
  }
}
