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

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AsyncApiBindingsReaderTest {

  @Test
  void messageBindingsThatAreNotAnObjectAreRejected() {
    assertInvalid("bindings: kafka");
  }

  @Test
  void referenceToSomethingThatIsNotAnObjectIsRejected() {
    assertInvalid("bindings: { $ref: '#/components/messageBindings/invalid' }");
  }

  private static void assertInvalid(String bindings) {
    UnifiedAsyncApi document =
        AsyncApiReader.read(
            "asyncapi.yaml",
            """
            asyncapi: 3.0.0
            servers:
              broker:
                host: localhost
                protocol: kafka
            channels:
              chat:
                messages:
                  greeting:
                    %s
            components:
              messageBindings:
                invalid: text
            """
                .formatted(bindings)
                .getBytes(StandardCharsets.UTF_8));
    AsyncApiBindingsReader reader = new AsyncApiBindingsReader(document.components());

    assertThatThrownBy(() ->
            reader.read(document.servers().get("broker"), document.channels().get("chat"), null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage(
            "Invalid AsyncAPI document: the bindings of message 'greeting' must be an object");
  }
}
