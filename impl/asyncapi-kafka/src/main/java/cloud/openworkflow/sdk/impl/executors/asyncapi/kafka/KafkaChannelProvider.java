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
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelProvider;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiMessageHandler;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiSubscriptionHandle;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;

/**
 * {@link AsyncApiChannelProvider} for the {@code kafka} and {@code kafka-secure} protocols. The
 * channel address is used as topic name, unless the Kafka channel binding defines another one, and
 * payloads are exchanged as JSON.
 *
 * <p>By default a subscription only receives messages published after it is established. Set {@code
 * group.id} to resume from the last message consumed by that group. Offsets are committed once the
 * message has been processed, so delivery is at least once. If not configured, {@code group.id} and
 * {@code client.id} are taken from the Kafka operation binding when it allows a single value.
 *
 * <p>The provider keeps connections open and must be closed by whoever creates it, after closing
 * the workflow application.
 */
public class KafkaChannelProvider implements AsyncApiChannelProvider, AutoCloseable {

  private final Map<String, Object> clientProperties;
  private final Map<Map<String, Object>, Producer<byte[], byte[]>> producers =
      new ConcurrentHashMap<>();
  private final Set<KafkaSubscription> subscriptions = ConcurrentHashMap.newKeySet();
  private final ExecutorService executor =
      Executors.newCachedThreadPool(
          Thread.ofPlatform().daemon().name("asyncapi-kafka-", 0).factory());

  public KafkaChannelProvider() {
    this(Map.of());
  }

  /**
   * @param clientProperties additional Kafka client properties, applied to producers and consumers
   */
  public KafkaChannelProvider(Map<String, Object> clientProperties) {
    this.clientProperties = Map.copyOf(clientProperties);
  }

  @Override
  public CompletableFuture<Void> publish(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {
    ProducerRecord<byte[], byte[]> message =
        KafkaMessages.toRecord(
            KafkaBindings.topic(info), KafkaBindings.messageKey(info), payload, headers);
    Map<String, Object> config = KafkaClientConfig.producer(info, clientProperties);
    // Sending blocks while the topic metadata is being fetched
    return CompletableFuture.runAsync(
        () -> {
          // Tokens are rotated, caching their producers would leak connections
          if (KafkaClientConfig.usesToken(info)) {
            try (Producer<byte[], byte[]> producer = newProducer(config)) {
              send(producer, message);
            }
          } else {
            send(producers.computeIfAbsent(config, KafkaChannelProvider::newProducer), message);
          }
        },
        executor);
  }

  @Override
  public AsyncApiSubscriptionHandle subscribe(
      AsyncApiChannelInfo info, AsyncApiMessageHandler messageHandler) {
    KafkaSubscription subscription =
        new KafkaSubscription(
            KafkaClientConfig.consumer(info, clientProperties),
            KafkaBindings.topic(info),
            messageHandler);
    subscriptions.add(subscription);
    subscription.closed().whenComplete((__, ex) -> subscriptions.remove(subscription));
    executor.execute(subscription);
    return subscription;
  }

  @Override
  public void close() {
    subscriptions.forEach(KafkaSubscription::unsubscribe);
    executor.shutdown();
    producers.values().forEach(Producer::close);
    producers.clear();
  }

  private static Producer<byte[], byte[]> newProducer(Map<String, Object> config) {
    return new KafkaProducer<>(config, new ByteArraySerializer(), new ByteArraySerializer());
  }

  private static void send(
      Producer<byte[], byte[]> producer, ProducerRecord<byte[], byte[]> message) {
    CompletableFuture<Void> sent = new CompletableFuture<>();
    producer.send(
        message,
        (metadata, ex) -> {
          if (ex != null) {
            sent.completeExceptionally(ex);
          } else {
            sent.complete(null);
          }
        });
    sent.join();
  }
}
