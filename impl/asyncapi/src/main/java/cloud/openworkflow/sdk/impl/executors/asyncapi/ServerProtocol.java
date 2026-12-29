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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import java.util.Locale;
import java.util.Map;

record ServerProtocol(AsyncApiProtocol type, boolean secure) {

  // Secure variants allowed by AsyncAPI documents, which the DSL does not define
  private static final Map<String, AsyncApiProtocol> SECURE_VARIANTS =
      Map.of(
          "amqps", AsyncApiProtocol.AMQP,
          "https", AsyncApiProtocol.HTTP,
          "kafka-secure", AsyncApiProtocol.KAFKA,
          "mqtts", AsyncApiProtocol.MQTT,
          "secure-mqtt", AsyncApiProtocol.MQTT,
          "stomps", AsyncApiProtocol.STOMP,
          "wss", AsyncApiProtocol.WS);

  static ServerProtocol from(String protocol) {
    if (protocol == null) {
      throw new IllegalArgumentException("AsyncAPI server has no protocol defined");
    }
    String name = protocol.toLowerCase(Locale.ROOT);
    AsyncApiProtocol secureType = SECURE_VARIANTS.get(name);
    if (secureType != null) {
      return new ServerProtocol(secureType, true);
    }
    try {
      return new ServerProtocol(AsyncApiProtocol.fromValue(name), false);
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(
          "Unknown protocol '" + protocol + "' in AsyncAPI document", ex);
    }
  }
}
