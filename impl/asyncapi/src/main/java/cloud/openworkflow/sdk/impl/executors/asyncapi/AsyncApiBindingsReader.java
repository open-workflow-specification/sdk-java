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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class AsyncApiBindingsReader {

  private static final String BINDINGS = "bindings";
  private static final String NAME = "name";
  private static final String ONE_OF = "oneOf";

  private final ComponentReferences references;

  AsyncApiBindingsReader(Map<String, Object> components) {
    this.references = new ComponentReferences(components);
  }

  AsyncApiBindings read(
      UnifiedAsyncApi.Server server,
      UnifiedAsyncApi.Channel channel,
      UnifiedAsyncApi.Operation operation) {
    return new AsyncApiBindings(
        references.resolve(server.bindings(), "server bindings"),
        references.resolve(channel != null ? channel.bindings() : null, "channel bindings"),
        references.resolve(operation != null ? operation.bindings() : null, "operation bindings"),
        messages(channel, operation));
  }

  private Map<String, Map<String, Object>> messages(
      UnifiedAsyncApi.Channel channel, UnifiedAsyncApi.Operation operation) {
    Map<String, Map<String, Object>> result = new LinkedHashMap<>();
    if (operation != null && operation.message() != null) {
      addV2Messages(result, operation.message());
    } else if (channel != null && channel.messages() != null) {
      channel
          .messages()
          .forEach((name, message) -> {
            if (isSupported(operation, name)) {
              add(result, name, references.dereference(message));
            }
          });
    }
    return result;
  }

  private void addV2Messages(Map<String, Map<String, Object>> result, Object definition) {
    Map<String, Object> message = references.dereference(definition);
    if (message.get(ONE_OF) instanceof List<?> alternatives) {
      alternatives.forEach(alternative -> addV2Messages(result, alternative));
    } else {
      String name =
          message.get(NAME) instanceof String value ? value : "message" + (result.size() + 1);
      add(result, name, message);
    }
  }

  private void add(
      Map<String, Map<String, Object>> result, String name, Map<String, Object> message) {
    result.put(
        name, references.resolve(message.get(BINDINGS), "bindings of message '" + name + "'"));
  }

  private static boolean isSupported(UnifiedAsyncApi.Operation operation, String messageName) {
    return operation == null
        || operation.messages() == null
        || operation.messages().stream()
            .anyMatch(ref -> messageName.equals(ComponentReferences.lastSegment(ref)));
  }
}
