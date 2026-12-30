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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class ImmutableCopies {

  private ImmutableCopies() {}

  static <K, V> Map<K, V> copyOrNull(Map<K, V> map) {
    return map != null ? Collections.unmodifiableMap(new LinkedHashMap<>(map)) : null;
  }

  static <T> List<T> copyOrNull(List<T> list) {
    return list != null ? Collections.unmodifiableList(new ArrayList<>(list)) : null;
  }

  static <K, V> Map<K, V> copyOrEmpty(Map<K, V> map) {
    return map != null ? copyOrNull(map) : Map.of();
  }
}
