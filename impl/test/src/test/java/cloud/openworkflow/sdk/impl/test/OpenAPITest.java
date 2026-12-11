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
package cloud.openworkflow.sdk.impl.test;

import static cloud.openworkflow.sdk.api.WorkflowReader.readWorkflowFromClasspath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.http.JdkURITemplateResolver;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.http.DefaultHttpTransportFactory;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

public class OpenAPITest {

  private static WorkflowApplication defaultApp;
  private static WorkflowApplication jakartaApp;
  private static byte[] yaml;
  private static String dateBefore;

  private MockWebServer authServer;
  private MockWebServer openApiServer;
  private MockWebServer restServer;
  private Buffer yamlBuffer;

  private static String PROJECT_JSON_SUCCESS =
      """
      {
          "success": true,
          "data": {
              "id": 55504,
              "name": "CRM",
              "code": "crm-20251111",
              "ownerId": 12345,
              "members": [
                  12345,
                  67890
              ],
              "created_at": "2025-09-20T00:58:50.170784Z"
          }
      }
      """;

  private static String PROJECT_JSON_FALSE =
      """
      {
          "success": false,
          "error": {
              "code": "PROJECT_CONFLICT",
              "message": "A project with the code crm-2025 already exists.",
              "details": null
          }
      }
      """;

  private static String PROJECT_GET_JSON_POSITIVE =
      """
      {
        "success": true,
        "data": {
          "id": 40099,
          "name": "Severus Calix",
          "email": "severus.calix@hive-terra.example.com"
        },
        "meta": {
          "request_id": "req_terra123def456",
          "timestamp": "999.M41-01-20T12:00:00Z"
        }
      }
      """;

  @BeforeAll
  static void init() throws IOException {

    dateBefore =
        OffsetDateTime.now(java.time.ZoneOffset.UTC).format(DateTimeFormatter.RFC_1123_DATE_TIME);
    try (InputStream is = OpenAPITest.class.getResourceAsStream("/schema/openapi/openapi.yaml")) {
      yaml = is.readAllBytes();
    }
    defaultApp =
        WorkflowApplication.builder()
            .withHttpTransportFactory(new DefaultHttpTransportFactory())
            .withURITemplateResolver(new JdkURITemplateResolver())
            .build();
    jakartaApp = WorkflowApplication.builder().build();
  }

  @AfterAll
  static void cleanup() {
    defaultApp.close();
    jakartaApp.close();
  }

  @BeforeEach
  void setUp() throws IOException {
    authServer = new MockWebServer();
    authServer.start(8888);

    openApiServer = new MockWebServer();
    openApiServer.start(8887);

    restServer = new MockWebServer();
    restServer.start(8886);

    yamlBuffer = new Buffer();
    yamlBuffer.write(yaml);
  }

  @AfterEach
  void tearDown() throws IOException {
    authServer.shutdown();
    openApiServer.shutdown();
    restServer.shutdown();
  }

  private static List<WorkflowApplication> applications() {
    return List.of(defaultApp, jakartaApp);
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPIBearerQueryInlinedBodyWithPositiveResponse(WorkflowApplication app)
      throws InterruptedException, IOException {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/project-post-positive.yaml");

    openApiServer.enqueue(
        new MockResponse()
            .setBody(yamlBuffer)
            .setHeader("Content-Type", "application/yaml")
            .setHeader("last-modified", dateBefore)
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody(PROJECT_JSON_SUCCESS)
            .setHeader("Content-Type", "application/json")
            .setResponseCode(201));

    Map<String, Object> result =
        app.workflowDefinition(workflow).instance().start().join().asMap().orElseThrow();

    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("POST");
    assertThat(restRequest.getPath()).startsWith("/api/v1/projects?");
    assertThat(restRequest.getPath()).contains("notifyMembers=true");
    assertThat(restRequest.getPath()).contains("validateOnly=false");
    assertThat(restRequest.getPath()).contains("lang=en");
    assertThat(restRequest.getHeader("Content-Type")).isEqualTo("application/json");
    assertThat(restRequest.getHeader("Authorization"))
        .isEqualTo("Bearer eyJhbnNpc2l0b3IuYm9sdXMubWFnbnVz");

    assertThat(result.get("success")).isEqualTo(true);
    Map<String, Object> data = (Map<String, Object>) result.get("data");
    assertThat(data.get("id")).isEqualTo(55504);
    assertThat(data.get("name")).isEqualTo("CRM");
    assertThat(data.get("code")).isEqualTo("crm-20251111");
    assertThat(data.get("ownerId")).isEqualTo(12345);
    assertThat(data.get("created_at")).isEqualTo("2025-09-20T00:58:50.170784Z");
    assertThat(data).containsKey("members");
    List<Integer> members = (List<Integer>) data.get("members");
    assertThat(members).hasSize(2);
    assertThat(members.get(0)).isEqualTo(12345);
    assertThat(members.get(1)).isEqualTo(67890);
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPIBearerQueryInlinedBodyWithNegativeResponse(WorkflowApplication app)
      throws IOException, InterruptedException {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/project-post-positive.yaml");

    openApiServer.enqueue(
        new MockResponse()
            .setBody(yamlBuffer)
            .setHeader("Content-Type", "application/yaml")
            .setHeader("last-modified", dateBefore)
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody(PROJECT_JSON_FALSE)
            .setHeader("Content-Type", "application/json")
            .setResponseCode(409));

    assertThatThrownBy(
            () -> app.workflowDefinition(workflow).instance().start().join().asMap().orElseThrow())
        .cause()
        .isInstanceOf(WorkflowException.class)
        .hasMessageContaining("status=409");

    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("POST");
    assertThat(restRequest.getPath()).startsWith("/api/v1/projects");
    assertThat(restRequest.getPath()).contains("notifyMembers=true");
    assertThat(restRequest.getPath()).contains("validateOnly=false");
    assertThat(restRequest.getPath()).contains("lang=en");
    assertThat(restRequest.getHeader("Content-Type")).isEqualTo("application/json");
    assertThat(restRequest.getHeader("Authorization"))
        .isEqualTo("Bearer eyJhbnNpc2l0b3IuYm9sdXMubWFnbnVz");
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPIGetWithPositiveResponse(WorkflowApplication app)
      throws InterruptedException, IOException {

    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/get-user-get-request.yaml");

    openApiServer.enqueue(
        new MockResponse()
            .setBody(yamlBuffer)
            .setHeader("Content-Type", "application/yaml")
            .setHeader("last-modified", dateBefore)
            .setResponseCode(200));

    openApiServer.enqueue(
        new MockResponse()
            .setHeader(
                "last-modified",
                OffsetDateTime.now(java.time.ZoneOffset.UTC)
                    .format(DateTimeFormatter.RFC_1123_DATE_TIME))
            .setResponseCode(304));

    restServer.enqueue(
        new MockResponse()
            .setBody(PROJECT_GET_JSON_POSITIVE)
            .setHeader("Content-Type", "application/json")
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody(PROJECT_GET_JSON_POSITIVE)
            .setHeader("Content-Type", "application/json")
            .setResponseCode(200));

    WorkflowDefinition definition = app.workflowDefinition(workflow);
    assertData(definition.instance().start().join().asMap().orElseThrow());
    RecordedRequest openAPIRequest = openApiServer.takeRequest();
    assertThat(openAPIRequest.getMethod()).isEqualTo("GET");

    assertData(definition.instance().start().join().asMap().orElseThrow());
    openAPIRequest = openApiServer.takeRequest();
    assertThat(openAPIRequest.getMethod()).isEqualTo("HEAD");
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPISameNameBoundToPathAndInheritedQuery(WorkflowApplication app)
      throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/get-item-shared-param-name.yaml");

    Buffer schema = new Buffer();
    try (InputStream is =
        OpenAPITest.class.getResourceAsStream("/schema/openapi/openapi-shared-param-name.yaml")) {
      schema.write(is.readAllBytes());
    }
    openApiServer.enqueue(
        new MockResponse()
            .setBody(schema)
            .setHeader("Content-Type", "application/yaml")
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody("{\"success\": true}")
            .setHeader("Content-Type", "application/json")
            .setResponseCode(200));

    app.workflowDefinition(workflow).instance().start().get();

    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("GET");
    assertThat(restRequest.getPath()).isEqualTo("/api/v1/items/abc?id=abc");
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPIWithRelativeServerURI(WorkflowApplication app) throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/get-item-relative-server.yaml");

    Buffer schema = new Buffer();
    try (InputStream is =
        OpenAPITest.class.getResourceAsStream("/schema/openapi/openapi-relative-server.yaml")) {
      schema.write(is.readAllBytes());
    }
    restServer.enqueue(
        new MockResponse()
            .setBody(schema)
            .setHeader("Content-Type", "application/yaml")
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody(
                "{\"success\": true, \"data\": {\"id\": \"item123\", \"name\": \"Test Item\"}}")
            .setHeader("Content-Type", "application/json")
            .setResponseCode(200));

    Map<String, Object> result =
        app.workflowDefinition(workflow).instance().start().get().asMap().orElseThrow();

    RecordedRequest schemaRequest = restServer.takeRequest();
    assertThat(schemaRequest.getMethod()).isEqualTo("GET");
    assertThat(schemaRequest.getPath()).isEqualTo("/schema/openapi-relative-server.yaml");

    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("GET");
    // Verify that the relative server URL (/api/v2) was resolved against the document URI
    // The document is at http://127.0.0.1:8886/schema/openapi-relative-server.yaml
    // So the relative server /api/v2 should resolve to http://127.0.0.1:8886/api/v2
    assertThat(restRequest.getPath()).isEqualTo("/api/v2/items/item123");

    assertThat(result.get("success")).isEqualTo(true);
    Map<String, Object> data = (Map<String, Object>) result.get("data");
    assertThat(data.get("id")).isEqualTo("item123");
    assertThat(data.get("name")).isEqualTo("Test Item");
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  public void testOpenAPIGetWithPositiveResponseAndVars(WorkflowApplication app) throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/openapi/get-user-get-request-vars.yaml");

    openApiServer.enqueue(
        new MockResponse()
            .setBody(yamlBuffer)
            .setHeader("Content-Type", "application/yaml")
            .setHeader("last-modified", dateBefore)
            .setResponseCode(200));

    restServer.enqueue(
        new MockResponse()
            .setBody(PROJECT_GET_JSON_POSITIVE)
            .setHeader("Content-Type", "application/json")
            .setResponseCode(200));

    Map<String, Object> params =
        Map.of(
            "userId",
            40099,
            "id",
            "id",
            "name",
            "name",
            "email",
            "email",
            "include_deleted",
            "false",
            "lang",
            "en",
            "format",
            "full",
            "limit",
            20);

    Map<String, Object> result =
        app.workflowDefinition(workflow).instance(params).start().get().asMap().orElseThrow();

    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("GET");
    assertThat(restRequest.getPath()).startsWith("/api/v1/users/40099");

    assertThat(result).containsKey("data");
    Map<String, Object> data = (Map<String, Object>) result.get("data");
    assertThat(data.get("id")).isEqualTo(40099);
    assertThat(data.get("name")).isEqualTo("Severus Calix");
    assertThat(data.get("email")).isEqualTo("severus.calix@hive-terra.example.com");
  }

  private void assertData(Map<String, Object> result) throws InterruptedException {
    RecordedRequest restRequest = restServer.takeRequest();
    assertThat(restRequest.getMethod()).isEqualTo("GET");
    assertThat(restRequest.getPath()).startsWith("/api/v1/users/40099?");

    assertThat(result).containsKey("data");
    Map<String, Object> data = (Map<String, Object>) result.get("data");
    assertThat(data.get("id")).isEqualTo(40099);
    assertThat(data.get("name")).isEqualTo("Severus Calix");
    assertThat(data.get("email")).isEqualTo("severus.calix@hive-terra.example.com");
  }
}
