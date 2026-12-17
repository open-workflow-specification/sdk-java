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

import static cloud.openworkflow.sdk.impl.LifecycleEventsUtils.publishEvent;

import cloud.openworkflow.sdk.api.types.CorrelateProperty;
import cloud.openworkflow.sdk.api.types.EventFilterCorrelate;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCorrelationCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCorrelationStartedEvent;
import io.cloudevents.CloudEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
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
  private final AtomicBoolean requireSync;

  private CorrelationsPredicate(
      WorkflowApplication app, Collection<CorrelationPredicate> predicates, boolean requireSync) {
    this.app = app;
    this.predicates = predicates;
    this.requireSync = new AtomicBoolean(requireSync);
  }

  public static CloudEventPredicate from(WorkflowApplication app, EventFilterCorrelate correlate) {
    if (correlate == null || correlate.getAdditionalProperties().isEmpty()) {
      return CloudEventPredicate.ALWAYS_TRUE;
    }
    Collection<CorrelationPredicate> predicates = new ArrayList<>();
    boolean requireSync = false;
    for (Entry<String, CorrelateProperty> entry : correlate.getAdditionalProperties().entrySet()) {
      predicates.add(
          CorrelationPredicate.from(app.expressionFactory(), entry.getKey(), entry.getValue()));
      if (entry.getValue().getExpect() == null) {
        requireSync = true;
      }
    }
    return new CorrelationsPredicate(app, predicates, requireSync);
  }

  @Override
  public boolean test(CloudEvent cloudEvent, WorkflowContext workflow, TaskContext task) {
    if (predicates.isEmpty()) {
      return true;
    }
    WorkflowModel eventModel = app.modelFactory().from(cloudEvent);
    if (requireSync.get() && task != null) {
      synchronized (task.correlatedValues()) {
        Map<String, Object> resultValues = new HashMap<>();
        boolean result = test(eventModel, workflow, task, task.correlatedValues(), resultValues);
        if (result) {
          resultValues.forEach(task.correlatedValues()::putIfAbsent);
        }
        return result;
      }
    } else {
      return test(eventModel, workflow, task, Map.of(), new HashMap<>());
    }
  }

  private boolean test(
      WorkflowModel eventModel,
      WorkflowContext workflow,
      TaskContext task,
      Map<String, Object> firstValues,
      Map<String, Object> correlatedValues) {
    publishEvent(
        workflow,
        l -> l.onWorkflowCorrelationStarted(new WorkflowCorrelationStartedEvent(workflow)));
    boolean result = true;
    Iterator<CorrelationPredicate> iter = predicates.iterator();
    while (result && iter.hasNext()) {
      CorrelationPredicate predicate = iter.next();
      Object eventValue = predicate.fromResolver.apply(workflow, task, eventModel);
      if (eventValue == null) {
        logger.debug("Correlation from expression returned null");
        result = false;
      } else {
        correlatedValues.put(predicate.correlationKey(), eventValue);
        Object expectedValue =
            predicate.expectResolver == null
                ? expectedValue = firstValues.getOrDefault(predicate.correlationKey, eventValue)
                : predicate.expectResolver.apply(
                    workflow, task, task != null ? task.input() : eventModel);
        logger.debug(
            "Correlation key {}, eventValue='{}', expectedValue='{}'",
            predicate.correlationKey,
            eventValue,
            expectedValue);
        result = Objects.equals(eventValue, expectedValue);
      }
    }
    final Map<String, Object> toBePublished = result ? correlatedValues : null;
    publishEvent(
        workflow,
        l ->
            l.onWorkflowCorrelationCompleted(
                new WorkflowCorrelationCompletedEvent(workflow, toBePublished)));
    return result;
  }
}
