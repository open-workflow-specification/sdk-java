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
package cloud.openworkflow.sdk.impl.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiBindings;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiInboundMessage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AsyncApiImmutabilityTest {

  @Test
  void inboundMessageCopiesHeaders() {
    Map<String, Object> headers = headers();
    AsyncApiInboundMessage message =
        new AsyncApiInboundMessage(Map.of(), headers, Optional.empty());

    headers.clear();

    assertThat(message.headers()).containsExactlyEntriesOf(headers());
    assertUnmodifiable(message.headers());
  }

  @Test
  void bindingsAreCopied() {
    Map<String, Object> bindings = headers();
    Map<String, Map<String, Object>> messages = new LinkedHashMap<>(Map.of("greeting", bindings));
    AsyncApiBindings copy = new AsyncApiBindings(bindings, bindings, bindings, messages);

    bindings.clear();
    messages.clear();

    assertThat(copy)
        .isEqualTo(
            new AsyncApiBindings(headers(), headers(), headers(), Map.of("greeting", headers())));
    assertUnmodifiable(copy.server());
    assertUnmodifiable(copy.channel());
    assertUnmodifiable(copy.operation());
    assertUnmodifiable(copy.messages());
    assertUnmodifiable(copy.messages().get("greeting"));
  }

  private static Map<String, Object> headers() {
    Map<String, Object> headers = new LinkedHashMap<>();
    headers.put("z", 1);
    headers.put("a", null);
    headers.put("m", 2);
    return headers;
  }

  private static void assertUnmodifiable(Map<String, ?> map) {
    assertThatThrownBy(() -> map.remove("any")).isInstanceOf(UnsupportedOperationException.class);
  }
}
