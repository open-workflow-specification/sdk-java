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

import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class AsyncApiNativeConfigTest {

  private static final String REFLECT_CONFIG =
      "META-INF/native-image/cloud.openworkflow.sdk/openworkflow-impl-asyncapi/reflect-config.json";

  @Test
  void documentIsRegisteredForReflection() throws IOException {
    assertThat(registeredClasses())
        .containsExactlyInAnyOrderElementsOf(
            Stream.concat(
                    Stream.of(UnifiedAsyncApi.class),
                    Stream.of(UnifiedAsyncApi.class.getDeclaredClasses()))
                .map(Class::getName)
                .toList());
  }

  private static List<String> registeredClasses() throws IOException {
    try (InputStream in =
        UnifiedAsyncApi.class.getClassLoader().getResourceAsStream(REFLECT_CONFIG)) {
      return JsonUtils.mapper()
          .readTree(in)
          .valueStream()
          .map(c -> c.get("name").asString())
          .toList();
    }
  }
}
