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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AsyncApiReaderTest {

  @Test
  void documentIsUnmodifiableAndKeepsAbsentSections() {
    UnifiedAsyncApi document =
        AsyncApiReader.read(
            "asyncapi.yaml",
            """
            asyncapi: 3.0.0
            servers:
              broker:
                host: localhost
                protocol: kafka
                bindings:
                  kafka:
            channels:
              messages:
                address: topic
            """
                .getBytes(StandardCharsets.UTF_8));

    assertUnmodifiable(document.servers());
    assertUnmodifiable(document.channels());
    assertUnmodifiable(document.servers().get("broker").bindings());
    assertThat(document.servers().get("broker").bindings()).containsEntry("kafka", null);
    assertThat(document.operations()).isNull();
  }

  private static void assertUnmodifiable(Map<String, ?> map) {
    assertThatThrownBy(() -> map.remove("any")).isInstanceOf(UnsupportedOperationException.class);
  }
}
