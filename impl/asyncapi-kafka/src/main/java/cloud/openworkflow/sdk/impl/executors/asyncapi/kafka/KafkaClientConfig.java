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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.security.oauthbearer.OAuthBearerLoginModule;
import org.apache.kafka.common.security.plain.PlainLoginModule;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;

class KafkaClientConfig {

  private static final String BASIC = "Basic";
  private static final String BEARER = "Bearer";

  private KafkaClientConfig() {}

  static Map<String, Object> producer(
      AsyncApiChannelInfo info, Map<String, Object> clientProperties) {
    Map<String, Object> config = common(info, clientProperties);
    config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    return Collections.unmodifiableMap(config);
  }

  static Map<String, Object> consumer(
      AsyncApiChannelInfo info, Map<String, Object> clientProperties) {
    Map<String, Object> config = common(info, clientProperties);
    KafkaBindings.groupId(info)
        .ifPresent(id -> config.putIfAbsent(ConsumerConfig.GROUP_ID_CONFIG, id));
    KafkaBindings.clientId(info)
        .ifPresent(id -> config.putIfAbsent(ConsumerConfig.CLIENT_ID_CONFIG, id));
    config.putIfAbsent(ConsumerConfig.GROUP_ID_CONFIG, "openworkflow-" + UUID.randomUUID());
    config.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
    config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
    config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
    config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
    return Collections.unmodifiableMap(config);
  }

  static boolean usesToken(AsyncApiChannelInfo info) {
    return info.authorization().filter(a -> BEARER.equalsIgnoreCase(a.scheme())).isPresent();
  }

  private static Map<String, Object> common(
      AsyncApiChannelInfo info, Map<String, Object> clientProperties) {
    if (info.protocol() != AsyncApiProtocol.KAFKA) {
      throw new IllegalArgumentException(
          "Protocol '" + info.protocol() + "' is not supported by the Kafka channel provider");
    }

    Map<String, Object> config = new HashMap<>();
    config.put(
        CommonClientConfigs.SECURITY_PROTOCOL_CONFIG,
        (info.authorization().isPresent() ? "SASL_" : "") + (info.secure() ? "SSL" : "PLAINTEXT"));
    config.putAll(clientProperties);
    config.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, info.serverUri().getRawAuthority());
    info.authorization().ifPresent(authorization -> authenticate(config, authorization));
    return config;
  }

  private static void authenticate(
      Map<String, Object> config, AuthorizationDescriptor authorization) {
    if (BASIC.equalsIgnoreCase(authorization.scheme())) {
      String[] credentials =
          new String(Base64.getDecoder().decode(authorization.parameter()), StandardCharsets.UTF_8)
              .split(":", 2);
      config.put(SaslConfigs.SASL_MECHANISM, "PLAIN");
      config.put(
          SaslConfigs.SASL_JAAS_CONFIG,
          "%s required username=%s password=%s;"
              .formatted(
                  PlainLoginModule.class.getName(), quote(credentials[0]), quote(credentials[1])));
    } else if (BEARER.equalsIgnoreCase(authorization.scheme())) {
      config.put(SaslConfigs.SASL_MECHANISM, OAuthBearerLoginModule.OAUTHBEARER_MECHANISM);
      config.put(
          SaslConfigs.SASL_JAAS_CONFIG,
          "%s required %s=%s;"
              .formatted(
                  OAuthBearerLoginModule.class.getName(),
                  BearerTokenCallbackHandler.TOKEN_OPTION,
                  quote(authorization.parameter())));
      config.put(SaslConfigs.SASL_LOGIN_CALLBACK_HANDLER_CLASS, BearerTokenCallbackHandler.class);
    } else {
      throw new IllegalArgumentException(
          "Authentication scheme '" + authorization.scheme() + "' is not supported by Kafka");
    }
  }

  private static String quote(String value) {
    return '"'
        + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        + '"';
  }
}
