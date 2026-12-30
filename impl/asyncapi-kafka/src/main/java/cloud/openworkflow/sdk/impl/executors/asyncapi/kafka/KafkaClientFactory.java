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

import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import java.util.Map;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;

/**
 * Creates the Kafka clients used by {@link KafkaChannelProvider}, which owns and closes them.
 * Hence, clients shared with other components must not be returned.
 *
 * <p>The received configuration is complete, including servers, credentials and serializers. It is
 * immutable, copy it to change any property.
 *
 * <p>Implementations must be thread-safe, since clients can be requested from different threads.
 */
public interface KafkaClientFactory {

  /**
   * Creates a producer. It might be reused by other channels that share the same configuration.
   *
   * @param info the channel that requires the producer
   * @param config the producer configuration
   * @return a new producer
   */
  default Producer<byte[], byte[]> producer(AsyncApiChannelInfo info, Map<String, Object> config) {
    return new KafkaProducer<>(config);
  }

  /**
   * Creates a consumer. It is called once per subscription.
   *
   * @param info the channel to be consumed
   * @param config the consumer configuration
   * @return a new consumer
   */
  default Consumer<byte[], byte[]> consumer(AsyncApiChannelInfo info, Map<String, Object> config) {
    return new KafkaConsumer<>(config);
  }
}
