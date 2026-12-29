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

import static org.assertj.core.api.Assertions.assertThat;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiBindings;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class KafkaClientConfigTest {

  @Test
  void idsAreTakenFromBindings() {
    AsyncApiChannelInfo info =
        info(Map.of("groupId", Map.of("const", "group"), "clientId", Map.of("enum", List.of("c"))));

    assertThat(KafkaClientConfig.consumer(info, Map.of()))
        .containsEntry("group.id", "group")
        .containsEntry("client.id", "c");
  }

  @Test
  void clientPropertiesTakePrecedenceOverBindings() {
    AsyncApiChannelInfo info = info(Map.of("groupId", Map.of("const", "group")));

    assertThat(KafkaClientConfig.consumer(info, Map.of("group.id", "configured")))
        .containsEntry("group.id", "configured");
  }

  @Test
  void ambiguousBindingsAreIgnored() {
    AsyncApiChannelInfo info =
        info(
            Map.of(
                "groupId",
                Map.of("enum", List.of("a", "b")),
                "clientId",
                Map.of("type", "string")));

    Map<String, Object> config = KafkaClientConfig.consumer(info, Map.of());

    assertThat((String) config.get("group.id")).startsWith("openworkflow-");
    assertThat(config).doesNotContainKey("client.id");
  }

  @Test
  void secureServersUseSsl() {
    assertThat(KafkaClientConfig.producer(info(Map.of(), Map.of(), true), Map.of()))
        .containsEntry("security.protocol", "SSL");
    assertThat(KafkaClientConfig.producer(info(Map.of(), Map.of(), false), Map.of()))
        .containsEntry("security.protocol", "PLAINTEXT");
  }

  @Test
  void messageKeyIsUsedOnlyIfThereIsASingleMessage() {
    Map<String, Object> keyed = Map.of("kafka", Map.of("key", Map.of("const", "k")));

    assertThat(KafkaBindings.messageKey(info(Map.of(), Map.of("a", keyed)))).contains("k");
    assertThat(KafkaBindings.messageKey(info(Map.of(), Map.of("a", keyed, "b", keyed)))).isEmpty();
  }

  private static AsyncApiChannelInfo info(Map<String, Object> operationBinding) {
    return info(operationBinding, Map.of());
  }

  private static AsyncApiChannelInfo info(
      Map<String, Object> operationBinding, Map<String, Map<String, Object>> messages) {
    return info(operationBinding, messages, false);
  }

  private static AsyncApiChannelInfo info(
      Map<String, Object> operationBinding,
      Map<String, Map<String, Object>> messages,
      boolean secure) {
    return new AsyncApiChannelInfo(
        URI.create("kafka://localhost:9092"),
        "topic",
        "receive",
        AsyncApiProtocol.KAFKA,
        secure,
        Optional.empty(),
        new AsyncApiBindings(Map.of(), Map.of(), Map.of("kafka", operationBinding), messages));
  }
}
