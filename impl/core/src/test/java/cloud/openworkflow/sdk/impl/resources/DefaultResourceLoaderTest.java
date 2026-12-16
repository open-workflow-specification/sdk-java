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
package cloud.openworkflow.sdk.impl.resources;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModelFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class DefaultResourceLoaderTest {

  private static final String TEST_CONTENT = "test content";

  @TempDir Path tempDir;

  private WorkflowApplication application;
  private DefaultResourceLoader resourceLoader;
  private WorkflowContext workflowContext;
  private TaskContext taskContext;
  private Path testFile;

  @BeforeEach
  void setup() throws IOException {
    WorkflowModelFactory modelFactory = mock(WorkflowModelFactory.class);
    application = WorkflowApplication.builder().withModelFactory(modelFactory).build();
    testFile = tempDir.resolve("test-resource.txt");
    Files.writeString(testFile, TEST_CONTENT);
    resourceLoader = new DefaultResourceLoader(application, tempDir);
    workflowContext = mock(WorkflowContext.class);
    taskContext = mock(TaskContext.class);
  }

  @AfterEach
  void tearDown() {
    if (resourceLoader != null) {
      resourceLoader.close();
    }
    if (application != null) {
      application.close();
    }
  }

  @Test
  void testOpaqueFileUri() throws ExecutionException, InterruptedException {
    assertThat(
            resourceLoader
                .loadURI(
                    URI.create("file:test-resource.txt"),
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(TEST_CONTENT);
  }

  @Test
  void testHierarchicalFileUri() throws ExecutionException, InterruptedException {
    assertThat(
            resourceLoader
                .loadURI(
                    testFile.toUri(),
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(TEST_CONTENT);
  }

  @Test
  void testRelativePathWithoutScheme() throws ExecutionException, InterruptedException {
    assertThat(
            resourceLoader
                .loadURI(
                    URI.create("test-resource.txt"),
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(TEST_CONTENT);
  }

  @Test
  void testRelativePathFallsBackToClasspath()
      throws ExecutionException, InterruptedException, IOException {
    String classpathResource = "schema/openapi/petstore.json";
    String expected;
    try (InputStream is = getClass().getResourceAsStream("/" + classpathResource)) {
      expected = new String(is.readAllBytes());
    }
    assertThat(
            resourceLoader
                .loadURI(
                    URI.create(classpathResource),
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(expected);
  }

  @Test
  void testRelativePathNotFound() {
    assertThat(
            resourceLoader.loadURI(
                URI.create("does-not-exist.json"),
                DefaultResourceLoaderTest::bytesToString,
                null,
                workflowContext,
                taskContext))
        .failsWithin(Duration.ofSeconds(1));
  }

  @Test
  void testAbsolutePathWithFileScheme() throws ExecutionException, InterruptedException {
    assertThat(
            resourceLoader
                .loadURI(
                    URI.create("file://" + testFile.toAbsolutePath()),
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(TEST_CONTENT);
  }

  @Test
  void testResourceCaching() throws ExecutionException, InterruptedException {
    URI uri = URI.create("file:test-resource.txt");
    assertThat(
            resourceLoader
                .loadURI(
                    uri,
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get())
        .isEqualTo(TEST_CONTENT)
        .isSameAs(
            resourceLoader
                .loadURI(
                    uri,
                    DefaultResourceLoaderTest::bytesToString,
                    null,
                    workflowContext,
                    taskContext)
                .get());
  }

  private static String bytesToString(String name, byte[] bytes) {
    return new String(bytes);
  }
}
