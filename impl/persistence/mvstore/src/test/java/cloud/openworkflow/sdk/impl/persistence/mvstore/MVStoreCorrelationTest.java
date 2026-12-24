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
package cloud.openworkflow.sdk.impl.persistence.mvstore;

import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceStore;
import cloud.openworkflow.sdk.impl.persistence.test.StoreScheduledEventAccumulatorPersistenceTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;

public class MVStoreCorrelationTest extends StoreScheduledEventAccumulatorPersistenceTest {

  private static final String DB_NAME = "dbtest.db";

  @Override
  protected PersistenceInstanceStore persistenceStore() {
    return new MVStorePersistenceStore(DB_NAME);
  }

  @AfterEach
  void destroy() throws IOException {
    Files.delete(Path.of(DB_NAME));
  }
}
