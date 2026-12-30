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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;

class KafkaProducerCacheTest {

  private final List<MockProducer<byte[], byte[]>> created = new ArrayList<>();
  private final KafkaProducerCache cache = new KafkaProducerCache();
  private boolean failOnClose;

  @Test
  void producerIsReused() {
    use(1);
    use(1);

    assertThat(created).hasSize(1);
  }

  @Test
  void leastRecentlyUsedProducerIsClosed() {
    for (int i = 0; i < KafkaProducerCache.MAX_PRODUCERS; i++) {
      use(i);
    }
    use(0);
    use(KafkaProducerCache.MAX_PRODUCERS);

    assertThat(created).filteredOn(MockProducer::closed).containsExactly(created.get(1));
  }

  @Test
  void producerInUseIsNotClosed() {
    cache.use(
        config(-1),
        this::create,
        inUse -> {
          for (int i = 0; i < KafkaProducerCache.MAX_PRODUCERS * 2; i++) {
            use(i);
          }
          assertThat(created.get(0).closed()).isFalse();
        });

    assertThat(created)
        .filteredOn(producer -> !producer.closed())
        .hasSize(KafkaProducerCache.MAX_PRODUCERS);
  }

  @Test
  void failingToCloseAnEvictedProducerDoesNotFailTheCaller() {
    failOnClose = true;
    for (int i = 0; i <= KafkaProducerCache.MAX_PRODUCERS; i++) {
      use(i);
    }

    assertThat(created.get(0).closed()).isTrue();
  }

  @Test
  void allProducersAreClosedEvenIfSomeFail() {
    failOnClose = true;
    use(1);
    use(2);
    use(3);

    assertThatThrownBy(cache::close)
        .isInstanceOf(KafkaException.class)
        .satisfies(ex -> assertThat(ex.getSuppressed()).hasSize(2));
    assertThat(created).hasSize(3).allMatch(MockProducer::closed);
  }

  private void use(int id) {
    cache.use(config(id), this::create, producer -> {});
  }

  private static Map<String, Object> config(int id) {
    return Map.of("id", id);
  }

  private Producer<byte[], byte[]> create(Map<String, Object> config) {
    MockProducer<byte[], byte[]> producer =
        new MockProducer<>(true, null, new ByteArraySerializer(), new ByteArraySerializer()) {
          @Override
          public void close() {
            super.close();
            if (failOnClose) {
              throw new KafkaException("close failed");
            }
          }
        };
    created.add(producer);
    return producer;
  }
}
