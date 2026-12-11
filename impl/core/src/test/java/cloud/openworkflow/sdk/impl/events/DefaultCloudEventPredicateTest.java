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

  @BeforeEach
  void setUp() {
    app = mock(WorkflowApplication.class);
    workflowContext = mock(WorkflowContext.class);
    taskContext = mock(TaskContext.class);
    templateResolver = mock(URITemplateResolver.class);
    workflowModel = mock(WorkflowModel.class);

    when(app.templateResolver()).thenReturn(templateResolver);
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
    EventProperties properties = new EventProperties();
    EventSource eventSource = new EventSource();
    UriTemplate uriTemplate = new UriTemplate();
    uriTemplate.setLiteralUriTemplate(template);
    eventSource.setUriTemplate(uriTemplate);
    properties.setSource(eventSource);
    return properties;
  }

  private EventProperties createEventPropertiesWithLiteralUri(String uri) {
    EventProperties properties = new EventProperties();
    EventSource eventSource = new EventSource();
    UriTemplate uriTemplate = new UriTemplate();
    uriTemplate.setLiteralUri(URI.create(uri));
    eventSource.setUriTemplate(uriTemplate);
    properties.setSource(eventSource);
    return properties;
  }

  private EventProperties createEventPropertiesWithType(String type) {
    EventProperties properties = new EventProperties();
    properties.setType(type);
    return properties;
  }

  private EventProperties createEventPropertiesWithTypeAndUriTemplate(
      String type, String template) {
    EventProperties properties = createEventPropertiesWithUriTemplate(template);
    properties.setType(type);
    return properties;
  }

  private EventProperties createEventPropertiesWithAllFilters(
      String id, String sourceTemplate, String subject, String contentType, String type) {
    EventProperties properties = createEventPropertiesWithUriTemplate(sourceTemplate);
    properties.setId(id);
    properties.setSubject(subject);
    properties.setDatacontenttype(contentType);
    properties.setType(type);
    return properties;
  }

  private void mockUriTemplateResolution(String template, String resolvedUri) {
    when(templateResolver.resolveTemplates(eq(template), anyMap()))
        .thenReturn(URI.create(resolvedUri));
  }
}
