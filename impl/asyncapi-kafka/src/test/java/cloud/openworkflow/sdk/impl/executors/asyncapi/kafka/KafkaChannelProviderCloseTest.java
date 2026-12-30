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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiBindings;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiSubscriptionHandle;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class KafkaChannelProviderCloseTest {

  private static final AsyncApiChannelInfo INFO =
      new AsyncApiChannelInfo(
          URI.create("kafka://localhost:9092"),
          "topic",
          "send",
          AsyncApiProtocol.KAFKA,
          Optional.empty(),
          new AsyncApiBindings(Map.of(), Map.of(), Map.of(), Map.of()));

  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final List<MockProducer<byte[], byte[]>> producers = new CopyOnWriteArrayList<>();
  private final List<MockConsumer<byte[], byte[]>> consumers = new CopyOnWriteArrayList<>();
  private final KafkaChannelProvider provider =
      KafkaChannelProvider.builder()
          .withExecutor(executor)
          .withClientFactory(
              new KafkaClientFactory() {
                @Override
                public Producer<byte[], byte[]> producer(
                    AsyncApiChannelInfo info, Map<String, Object> config) {
                  MockProducer<byte[], byte[]> producer =
                      new MockProducer<>(
                          true, null, new ByteArraySerializer(), new ByteArraySerializer());
                  producers.add(producer);
                  return producer;
                }

                @Override
                public Consumer<byte[], byte[]> consumer(
                    AsyncApiChannelInfo info, Map<String, Object> config) {
                  MockConsumer<byte[], byte[]> consumer =
                      new MockConsumer<>(OffsetResetStrategy.EARLIEST);
                  consumers.add(consumer);
                  return consumer;
                }
              })
          .build();

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  void closeClosesProducers() throws Exception {
    provider.publish(INFO, Map.of("a", 1), Map.of()).get(5, TimeUnit.SECONDS);

    provider.close();

    assertThat(producers).singleElement().matches(MockProducer::closed);
  }

  @Test
  void pendingPublishDoesNotCreateProducerAfterClose() throws Exception {
    CountDownLatch busy = blockExecutor();
    CompletableFuture<Void> pending = provider.publish(INFO, Map.of("a", 1), Map.of());

    provider.close();
    busy.countDown();

    assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(IllegalStateException.class);
    assertThat(producers).isEmpty();
  }

  @Test
  void queuedSubscriptionIsClosed() {
    CountDownLatch busy = blockExecutor();
    AsyncApiSubscriptionHandle queued =
        provider.subscribe(INFO, __ -> CompletableFuture.completedFuture(true));

    queued.unsubscribe();

    assertThat(queued.closed()).isCompleted();
    assertThat(consumers).singleElement().matches(MockConsumer::closed);
    busy.countDown();
  }

  @Test
  void closeDoesNotWaitForQueuedSubscriptions() {
    CountDownLatch busy = blockExecutor();
    provider.subscribe(INFO, __ -> CompletableFuture.completedFuture(true));

    assertTimeout(Duration.ofSeconds(2), provider::close);

    assertThat(consumers).singleElement().matches(MockConsumer::closed);
    busy.countDown();
  }

  @Test
  void closeWaitsForSubscriptionsUpToTheConfiguredTimeout() throws Exception {
    CountDownLatch polling = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    MockConsumer<byte[], byte[]> stuck =
        new MockConsumer<>(OffsetResetStrategy.EARLIEST) {
          @Override
          public ConsumerRecords<byte[], byte[]> poll(Duration timeout) {
            polling.countDown();
            await(release);
            return ConsumerRecords.empty();
          }
        };
    KafkaChannelProvider impatient =
        KafkaChannelProvider.builder()
            .withExecutor(executor)
            .withCloseTimeout(Duration.ofMillis(100))
            .withClientFactory(
                new KafkaClientFactory() {
                  @Override
                  public Consumer<byte[], byte[]> consumer(
                      AsyncApiChannelInfo info, Map<String, Object> config) {
                    return stuck;
                  }
                })
            .build();
    AsyncApiSubscriptionHandle subscription =
        impatient.subscribe(INFO, __ -> CompletableFuture.completedFuture(true));
    assertThat(polling.await(5, TimeUnit.SECONDS)).isTrue();

    assertTimeout(Duration.ofSeconds(2), impatient::close);

    assertThat(subscription.closed()).isNotDone();
    release.countDown();
    assertThat(subscription.closed()).succeedsWithin(Duration.ofSeconds(5));
    assertThat(stuck.closed()).isTrue();
  }

  @Test
  void negativeCloseTimeoutIsRejected() {
    KafkaChannelProvider.Builder builder = KafkaChannelProvider.builder();

    assertThatThrownBy(() -> builder.withCloseTimeout(Duration.ofSeconds(-1)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private CountDownLatch blockExecutor() {
    CountDownLatch busy = new CountDownLatch(1);
    executor.execute(() -> await(busy));
    return busy;
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void closedProviderRejectsPublishAndSubscribe() {
    provider.close();

    assertThat(provider.publish(INFO, Map.of("a", 1), Map.of()))
        .failsWithin(Duration.ZERO)
        .withThrowableThat()
        .withCauseInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> provider.subscribe(INFO, __ -> CompletableFuture.completedFuture(true)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(producers).isEmpty();
    assertThat(consumers).isEmpty();
  }
}
