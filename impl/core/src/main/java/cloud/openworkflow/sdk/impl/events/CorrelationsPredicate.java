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

import cloud.openworkflow.sdk.api.types.CorrelateProperty;
import cloud.openworkflow.sdk.api.types.EventFilterCorrelate;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class CorrelationsPredicate implements CloudEventPredicate {

  private static final Logger logger = LoggerFactory.getLogger(CorrelationsPredicate.class);

  private record CorrelationPredicate(
      String correlationKey,
      WorkflowValueResolver<Object> fromResolver,
      WorkflowValueResolver<Object> expectResolver) {

    static CorrelationPredicate from(
        ExpressionFactory factory, String key, CorrelateProperty correlate) {
      return new CorrelationPredicate(
          key,
          factory.resolveValue(ExpressionDescriptor.from(correlate.getFrom())),
          correlate.getExpect() == null
              ? null
              : factory.resolveValue(ExpressionDescriptor.from(correlate.getExpect())));
    }
  }

  private final WorkflowApplication app;
  private final Collection<CorrelationPredicate> predicates;

  private CorrelationsPredicate(
      WorkflowApplication app, Collection<CorrelationPredicate> predicates) {
    this.app = app;
    this.predicates = predicates;
  }

  public static CloudEventPredicate from(WorkflowApplication app, EventFilterCorrelate correlate) {
    return correlate != null
        ? new CorrelationsPredicate(
            app,
            correlate.getAdditionalProperties().entrySet().stream()
                .map(e ->
                    CorrelationPredicate.from(app.expressionFactory(), e.getKey(), e.getValue()))
                .toList())
        : CloudEventPredicate.ALWAYS_TRUE;
  }

  private Object correlationValue(
      String correlationKey, Object eventValue, WorkflowContext workflow, TaskContext task) {
    Object firstValue = null;
    if (task != null) {
      firstValue = task.correlations().putIfAbsent(correlationKey, eventValue);
    }

    if (firstValue == null && workflow != null) {
      firstValue = workflow.correlations().putIfAbsent(correlationKey, eventValue);
    }

    if (firstValue == null) {
      firstValue = app.correlations().putIfAbsent(correlationKey, eventValue);
    }

    return firstValue == null ? eventValue : firstValue;
  }

  @Override
  public boolean test(CloudEvent cloudEvent, WorkflowContext workflow, TaskContext task) {
    if (predicates.isEmpty()) {
      return true;
    }
    WorkflowModel eventModel = app.modelFactory().from(cloudEvent);
    boolean result = true;
    Iterator<CorrelationPredicate> iter = predicates.iterator();
    while (result && iter.hasNext()) {
      result = test(iter.next(), eventModel, workflow, task);
    }
    return result;
  }

  public boolean test(
      CorrelationPredicate predicate,
      WorkflowModel eventModel,
      WorkflowContext workflow,
      TaskContext task) {
    Object eventValue = predicate.fromResolver.apply(workflow, task, eventModel);
    if (eventValue == null) {
      logger.debug("Correlation from expression returned null");
      return false;
    } else {
      Object expectedValue =
          predicate.expectResolver == null
              ? correlationValue(predicate.correlationKey, eventValue, workflow, task)
              : predicate.expectResolver.apply(workflow, task, task.input());
      logger.debug(
          "Correlation key {}, eventValue='{}', expectedValue='{}'",
          predicate.correlationKey,
          eventValue,
          expectedValue);
      return Objects.equals(eventValue, expectedValue);
    }
  }
}
