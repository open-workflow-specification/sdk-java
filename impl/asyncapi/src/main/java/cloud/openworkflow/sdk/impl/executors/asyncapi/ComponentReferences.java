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
import java.util.List;
import java.util.Map;

class ComponentReferences {

  private static final String REF = "$ref";
  private static final String COMPONENTS = "#/components/";
  private static final int MAX_DEPTH = 32;

  private final Map<String, Object> components;

  ComponentReferences(Map<String, Object> components) {
    this.components = components != null ? components : Map.of();
  }

  @SuppressWarnings("unchecked")
  Map<String, Object> resolve(Object node, String description) {
    if (node == null) {
      return Map.of();
    }
    if (resolve(node, 0) instanceof Map<?, ?> resolved) {
      return (Map<String, Object>) resolved;
    }
    throw new IllegalArgumentException(
        "Invalid AsyncAPI document: the %s must be an object".formatted(description));
  }

  /** Follows the reference of the node itself, leaving untouched the ones in its content. */
  @SuppressWarnings("unchecked")
  Map<String, Object> dereference(Object node) {
    Object current = node;
    for (int depth = 0; depth <= MAX_DEPTH; depth++) {
      if (!(current instanceof Map<?, ?> map)) {
        return Map.of();
      }
      if (!(map.get(REF) instanceof String ref && ref.startsWith(COMPONENTS))) {
        return (Map<String, Object>) map;
      }
      current = find(ref);
    }
    throw circularReference();
  }

  static String lastSegment(Map<String, Object> reference) {
    return reference.get(REF) instanceof String ref
        ? unescape(ref.substring(ref.lastIndexOf('/') + 1))
        : null;
  }

  public static String unescape(String segment) {
    return segment.replace("~1", "/").replace("~0", "~");
  }

  private static IllegalArgumentException circularReference() {
    return new IllegalArgumentException("AsyncAPI document has circular references");
  }

  private Object resolve(Object node, int depth) {
    if (depth > MAX_DEPTH) {
      throw circularReference();
    }
    if (node instanceof List<?> list) {
      return list.stream().map(item -> resolve(item, depth + 1)).toList();
    }
    if (!(node instanceof Map<?, ?> map)) {
      return node;
    }
    if (map.get(REF) instanceof String ref && ref.startsWith(COMPONENTS)) {
      return resolve(find(ref), depth + 1);
    }
    Map<Object, Object> resolved = new LinkedHashMap<>();
    map.forEach((key, value) -> resolved.put(key, resolve(value, depth + 1)));
    return Collections.unmodifiableMap(resolved);
  }

  private Object find(String ref) {
    Object current = components;
    for (String segment : ref.substring(COMPONENTS.length()).split("/")) {
      String key = unescape(segment);
      current = current instanceof Map<?, ?> map ? map.get(key) : null;
    }
    if (current == null) {
      throw new IllegalArgumentException("Reference '" + ref + "' not found in AsyncAPI document");
    }
    return current;
  }
}
