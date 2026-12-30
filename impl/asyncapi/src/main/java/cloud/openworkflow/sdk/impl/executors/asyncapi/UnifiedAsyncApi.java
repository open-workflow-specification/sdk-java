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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
record UnifiedAsyncApi(
    String asyncapi,
    Map<String, Server> servers,
    Map<String, Channel> channels,
    Map<String, Operation> operations,
    Map<String, Object> components) {

  UnifiedAsyncApi {
    servers = ImmutableCopies.copyOrNull(servers);
    channels = ImmutableCopies.copyOrNull(channels);
    operations = ImmutableCopies.copyOrNull(operations);
    components = ImmutableCopies.copyOrNull(components);
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Server(
      String url,
      String host,
      String pathname,
      String protocol,
      Map<String, ServerVariable> variables,
      Map<String, Object> bindings) {

    Server {
      variables = ImmutableCopies.copyOrNull(variables);
      bindings = ImmutableCopies.copyOrNull(bindings);
    }

    String effectiveUrl() {
      if (host != null) {
        return host + (pathname != null ? pathname : "");
      }
      return url;
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record ServerVariable(
      @JsonProperty("default") String defaultValue,
      @JsonProperty("enum") List<String> enumValues,
      String description) {

    ServerVariable {
      enumValues = ImmutableCopies.copyOrNull(enumValues);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Channel(
      String address,
      Map<String, Object> messages,
      Map<String, Object> bindings,
      Operation publish,
      Operation subscribe) {

    Channel {
      messages = ImmutableCopies.copyOrNull(messages);
      bindings = ImmutableCopies.copyOrNull(bindings);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Operation(
      String action,
      OperationChannel channel,
      Map<String, Object> bindings,
      List<Map<String, Object>> messages,
      Map<String, Object> message) {

    Operation {
      bindings = ImmutableCopies.copyOrNull(bindings);
      messages = ImmutableCopies.copyOrNull(messages);
      message = ImmutableCopies.copyOrNull(message);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record OperationChannel(@JsonProperty("$ref") String ref) {
    String channelName() {
      if (ref != null && ref.startsWith("#/channels/")) {
        String substring = ref.substring("#/channels/".length());
        return ComponentReferences.unescape(substring);
      }
      return ref;
    }
  }

  boolean isV3() {
    return asyncapi != null && asyncapi.startsWith("3.");
  }
}
