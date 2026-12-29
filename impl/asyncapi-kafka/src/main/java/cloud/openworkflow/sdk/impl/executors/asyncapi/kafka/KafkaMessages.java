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

import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiInboundMessage;
import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import tools.jackson.core.JacksonException;

class KafkaMessages {

  static final String CORRELATION_ID_HEADER = "correlationId";

  private KafkaMessages() {}

  static ProducerRecord<byte[], byte[]> toRecord(
      String topic,
      Optional<String> key,
      Map<String, Object> payload,
      Map<String, Object> headers) {
    ProducerRecord<byte[], byte[]> message =
        new ProducerRecord<>(
            topic,
            key.map(k -> k.getBytes(StandardCharsets.UTF_8)).orElse(null),
            JsonUtils.mapper().writeValueAsBytes(payload));
    headers.forEach((name, value) -> message.headers().add(name, headerValue(value)));
    return message;
  }

  static AsyncApiInboundMessage fromRecord(ConsumerRecord<byte[], byte[]> message) {
    Map<String, Object> headers = new HashMap<>();
    for (Header header : message.headers()) {
      if (header.value() != null) {
        headers.put(header.key(), new String(header.value(), StandardCharsets.UTF_8));
      }
    }
    return new AsyncApiInboundMessage(
        payload(message.value()),
        headers,
        Optional.ofNullable((String) headers.get(CORRELATION_ID_HEADER)));
  }

  private static byte[] headerValue(Object value) {
    return value instanceof Map || value instanceof Iterable
        ? JsonUtils.mapper().writeValueAsBytes(value)
        : String.valueOf(value).getBytes(StandardCharsets.UTF_8);
  }

  private static Object payload(byte[] value) {
    if (value == null) {
      return null;
    }
    try {
      return JsonUtils.mapper().readValue(value, Object.class);
    } catch (JacksonException ex) {
      return new String(value, StandardCharsets.UTF_8);
    }
  }
}
