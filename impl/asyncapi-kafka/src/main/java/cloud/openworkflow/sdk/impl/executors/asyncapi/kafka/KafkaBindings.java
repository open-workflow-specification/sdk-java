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
package cloud.openworkflow.sdk.impl.executors.asyncapi.kafka;

import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import java.util.List;
import java.util.Map;
import java.util.Optional;

class KafkaBindings {

  private static final String KAFKA = "kafka";

  private KafkaBindings() {}

  static String topic(AsyncApiChannelInfo info) {
    return get(info.bindings().channel(), "topic")
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .orElse(info.channel());
  }

  static Optional<String> groupId(AsyncApiChannelInfo info) {
    return get(info.bindings().operation(), "groupId").flatMap(KafkaBindings::onlyValue);
  }

  static Optional<String> clientId(AsyncApiChannelInfo info) {
    return get(info.bindings().operation(), "clientId").flatMap(KafkaBindings::onlyValue);
  }

  static Optional<String> messageKey(AsyncApiChannelInfo info) {
    return info.bindings().messages().size() == 1
        ? get(info.bindings().messages().values().iterator().next(), "key")
            .flatMap(KafkaBindings::onlyValue)
        : Optional.empty();
  }

  private static Optional<Object> get(Map<String, Object> bindings, String field) {
    return bindings.get(KAFKA) instanceof Map<?, ?> kafka
        ? Optional.ofNullable(kafka.get(field))
        : Optional.empty();
  }

  // The binding is a schema describing the valid values, it can only be used if there is just one
  private static Optional<String> onlyValue(Object schema) {
    if (schema instanceof String value) {
      return Optional.of(value);
    }
    if (schema instanceof Map<?, ?> map) {
      if (map.get("const") instanceof String value) {
        return Optional.of(value);
      }
      if (map.get("enum") instanceof List<?> values
          && values.size() == 1
          && values.get(0) instanceof String value) {
        return Optional.of(value);
      }
    }
    return Optional.empty();
  }
}
