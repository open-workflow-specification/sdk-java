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
package cloud.openworkflow.sdk.impl.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cloud.openworkflow.sdk.api.types.EventProperties;
import cloud.openworkflow.sdk.api.types.EventSource;
import cloud.openworkflow.sdk.api.types.UriTemplate;
import cloud.openworkflow.sdk.http.URITemplateResolver;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultCloudEventPredicateTest {

  private WorkflowApplication app;
  private WorkflowContext workflowContext;
  private TaskContext taskContext;
  private URITemplateResolver templateResolver;
  private WorkflowModel workflowModel;
  private ExpressionFactory expressionFactory;

  @BeforeEach
  void setUp() {
    app = mock(WorkflowApplication.class);
    workflowContext = mock(WorkflowContext.class);
    taskContext = mock(TaskContext.class);
    templateResolver = mock(URITemplateResolver.class);
    workflowModel = mock(WorkflowModel.class);
    expressionFactory = mock(ExpressionFactory.class);

    when(app.templateResolver()).thenReturn(templateResolver);

    when(app.expressionFactory()).thenReturn(expressionFactory);

    when(expressionFactory.resolveMap(org.mockito.ArgumentMatchers.any(ExpressionDescriptor.class)))
        .thenAnswer(invocation -> {
          @SuppressWarnings("unchecked")
          Map<String, Object> map =
              (Map<String, Object>) ((ExpressionDescriptor) invocation.getArgument(0)).asObject();
          return (WorkflowValueResolver<Map<String, Object>>) (w, t, m) -> map;
        });

    when(taskContext.input()).thenReturn(workflowModel);

    when(workflowModel.asMap()).thenReturn(Optional.of(Map.of()));
  }

  @Test
  void testSourceUriTemplateWithSingleVariable() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithUriTemplate("https://shop.example/{tenant}"), app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testSourceUriTemplateWithMultipleVariables() {
    mockUriTemplateResolution(
        "https://{domain}.example/{tenant}/orders", "https://shop.example/acme/orders");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithUriTemplate(
                        "https://{domain}.example/{tenant}/orders"),
                    app)
                .test(
                    createCloudEvent(
                        "https://shop.example/acme/orders", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testSourceUriTemplateNoMatch() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithUriTemplate("https://shop.example/{tenant}"), app)
                .test(
                    createCloudEvent("https://different.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isFalse();
  }

  @Test
  void testSourceUriTemplateWithContextVariables() {
    mockUriTemplateResolution("https://shop.example/{$.input.tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithUriTemplate("https://shop.example/{$.input.tenant}"),
                    app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testSourceUriTemplateEmptyVariable() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithUriTemplate("https://shop.example/{tenant}"), app)
                .test(
                    createCloudEvent("https://shop.example/", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testSourceLiteralUriMatch() {
    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithLiteralUri("https://shop.example/acme"), app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testSourceLiteralUriNoMatch() {
    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithLiteralUri("https://shop.example/acme"), app)
                .test(
                    createCloudEvent("https://shop.example/other", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isFalse();
  }

  @Test
  void testMultipleFiltersWithUriTemplate() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithTypeAndUriTemplate(
                        "com.example.order.placed", "https://shop.example/{tenant}"),
                    app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testMultipleFiltersWithUriTemplateTypeMismatch() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithTypeAndUriTemplate(
                        "com.example.order.placed", "https://shop.example/{tenant}"),
                    app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.cancelled"),
                    workflowContext,
                    taskContext))
        .isFalse();
  }

  @Test
  void testAllFiltersWithUriTemplate() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithAllFilters(
                        "event-123",
                        "https://shop.example/{tenant}",
                        "order-subject",
                        "application/json",
                        "com.example.order.placed"),
                    app)
                .test(
                    createCloudEventWithAllAttributes(
                        "event-123",
                        "https://shop.example/acme",
                        "order-subject",
                        "application/json",
                        "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  @Test
  void testNoSourceFilter() {
    assertThat(
            new DefaultCloudEventPredicate(
                    createEventPropertiesWithType("com.example.order.placed"), app)
                .test(
                    createCloudEvent("https://shop.example/acme", "com.example.order.placed"),
                    workflowContext,
                    taskContext))
        .isTrue();
  }

  private CloudEvent createCloudEvent(String source, String type) {
    return CloudEventBuilder.v1()
        .withId("event-123")
        .withType(type)
        .withSource(URI.create(source))
        .build();
  }

  @Test
  void testExtensionAttributeMatch() {
    EventProperties properties =
        createEventPropertiesWithExtensions("com.example.order.placed", Map.of("tenant", "acme"));

    CloudEvent event =
        createCloudEventWithExtensions("com.example.order.placed", Map.of("tenant", "acme"));

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isTrue();
  }

  @Test
  void testExtensionAttributeNoMatch() {
    EventProperties properties =
        createEventPropertiesWithExtensions("com.example.order.placed", Map.of("tenant", "acme"));

    CloudEvent event =
        createCloudEventWithExtensions("com.example.order.placed", Map.of("tenant", "other"));

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isFalse();
  }

  @Test
  void testExtensionAttributeMissing() {
    EventProperties properties =
        createEventPropertiesWithExtensions("com.example.order.placed", Map.of("tenant", "acme"));

    CloudEvent event = createCloudEvent("https://shop.example", "com.example.order.placed");

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isFalse();
  }

  @Test
  void testMultipleExtensionAttributesMatch() {
    EventProperties properties =
        createEventPropertiesWithExtensions(
            "com.example.order.placed", Map.of("tenant", "acme", "region", "us-east"));

    CloudEvent event =
        createCloudEventWithExtensions(
            "com.example.order.placed", Map.of("tenant", "acme", "region", "us-east"));

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isTrue();
  }

  @Test
  void testMultipleExtensionAttributesPartialMatch() {
    EventProperties properties =
        createEventPropertiesWithExtensions(
            "com.example.order.placed", Map.of("tenant", "acme", "region", "us-east"));

    CloudEvent event =
        createCloudEventWithExtensions(
            "com.example.order.placed", Map.of("tenant", "acme", "region", "eu-west"));

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isFalse();
  }

  @Test
  void testExtensionAttributeWithTypeAndSourceFilters() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    EventProperties properties =
        createEventPropertiesWithTypeAndUriTemplate(
                "com.example.order.placed", "https://shop.example/{tenant}")
            .withAdditionalProperty("tenant", "acme");

    CloudEvent event =
        CloudEventBuilder.v1()
            .withId("event-123")
            .withType("com.example.order.placed")
            .withSource(URI.create("https://shop.example/acme"))
            .withExtension("tenant", "acme")
            .build();

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isTrue();
  }

  @Test
  void testExtensionAttributeWithAdditionalUnfilteredExtensions() {
    EventProperties properties =
        createEventPropertiesWithExtensions("com.example.order.placed", Map.of("tenant", "acme"));

    CloudEvent event =
        createCloudEventWithExtensions(
            "com.example.order.placed",
            Map.of("tenant", "acme", "region", "us-east", "traceparent", "00-trace-id"));

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .as(
            "Event with additional unfiltered extensions should match when all filtered extensions are present")
        .isTrue();
  }

  @Test
  void testExtensionAttributeWithAllFilters() {
    mockUriTemplateResolution("https://shop.example/{tenant}", "https://shop.example/acme");

    EventProperties properties =
        createEventPropertiesWithAllFilters(
                "event-123",
                "https://shop.example/{tenant}",
                "order-subject",
                "application/json",
                "com.example.order.placed")
            .withAdditionalProperty("tenant", "acme")
            .withAdditionalProperty("priority", "high");

    CloudEvent event =
        CloudEventBuilder.v1()
            .withId("event-123")
            .withType("com.example.order.placed")
            .withSource(URI.create("https://shop.example/acme"))
            .withSubject("order-subject")
            .withDataContentType("application/json")
            .withExtension("tenant", "acme")
            .withExtension("priority", "high")
            .build();

    assertThat(
            new DefaultCloudEventPredicate(properties, app)
                .test(event, workflowContext, taskContext))
        .isTrue();
  }

  private CloudEvent createCloudEventWithAllAttributes(
      String id, String source, String subject, String contentType, String type) {
    return CloudEventBuilder.v1()
        .withId(id)
        .withType(type)
        .withSource(URI.create(source))
        .withSubject(subject)
        .withDataContentType(contentType)
        .build();
  }

  private EventProperties createEventPropertiesWithUriTemplate(String template) {
    UriTemplate uriTemplate = new UriTemplate().withLiteralUriTemplate(template);
    EventSource eventSource = new EventSource().withUriTemplate(uriTemplate);
    return new EventProperties().withSource(eventSource);
  }

  private EventProperties createEventPropertiesWithLiteralUri(String uri) {
    UriTemplate uriTemplate = new UriTemplate().withLiteralUri(URI.create(uri));
    EventSource eventSource = new EventSource().withUriTemplate(uriTemplate);
    return new EventProperties().withSource(eventSource);
  }

  private EventProperties createEventPropertiesWithType(String type) {
    return new EventProperties().withType(type);
  }

  private EventProperties createEventPropertiesWithTypeAndUriTemplate(
      String type, String template) {
    return createEventPropertiesWithUriTemplate(template).withType(type);
  }

  private EventProperties createEventPropertiesWithAllFilters(
      String id, String sourceTemplate, String subject, String contentType, String type) {
    return createEventPropertiesWithUriTemplate(sourceTemplate)
        .withId(id)
        .withSubject(subject)
        .withDatacontenttype(contentType)
        .withType(type);
  }

  private EventProperties createEventPropertiesWithExtensions(
      String type, Map<String, Object> extensions) {
    EventProperties properties = new EventProperties().withType(type);
    extensions.forEach(properties::withAdditionalProperty);
    return properties;
  }

  private CloudEvent createCloudEventWithExtensions(String type, Map<String, Object> extensions) {
    CloudEventBuilder builder =
        CloudEventBuilder.v1()
            .withId("event-123")
            .withType(type)
            .withSource(URI.create("https://shop.example"));

    for (Map.Entry<String, Object> entry : extensions.entrySet()) {
      builder.withExtension(entry.getKey(), String.valueOf(entry.getValue()));
    }

    return builder.build();
  }

  private void mockUriTemplateResolution(String template, String resolvedUri) {
    when(templateResolver.resolveTemplates(eq(template), anyMap()))
        .thenReturn(URI.create(resolvedUri));
  }
}
