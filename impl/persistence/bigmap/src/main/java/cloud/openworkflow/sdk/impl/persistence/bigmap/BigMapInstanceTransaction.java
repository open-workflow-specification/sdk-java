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
package cloud.openworkflow.sdk.impl.persistence.bigmap;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionData;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceInfo;
import cloud.openworkflow.sdk.impl.persistence.PersistenceInstanceTransaction;
import cloud.openworkflow.sdk.impl.persistence.PersistenceTaskInfo;
import cloud.openworkflow.sdk.impl.persistence.PersistenceWorkflowInfo;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public abstract class BigMapInstanceTransaction<V, T, S, A, C, P>
    implements PersistenceInstanceTransaction {

  @Override
  public void writeInstanceData(WorkflowContextData workflowContext) {
    String key = key(workflowContext);
    instanceData(workflowContext.definition())
        .put(key, marshallInstance(workflowContext.instanceData()));
    applicationData()
        .put(key, marshallApplicationId(workflowContext.definition().application().id()));
  }

  @Override
  public void writeRetryTask(WorkflowContextData workflowContext, TaskContextData taskContext) {
    tasks(key(workflowContext))
        .put(
            taskContext.position().jsonPointer(),
            marshallTaskRetried(workflowContext, (TaskContext) taskContext));
  }

  @Override
  public void writeCompletedTask(WorkflowContextData workflowContext, TaskContextData taskContext) {
    tasks(key(workflowContext))
        .put(
            taskContext.position().jsonPointer(),
            marshallTaskCompleted(workflowContext, (TaskContext) taskContext));
  }

  @Override
  public Stream<PersistenceWorkflowInfo> scanAll(
      String applicationId, WorkflowDefinition definition) {
    Map<String, V> instances = instanceData(definition);
    Map<String, A> applicationData = applicationData();
    Map<String, S> status = status(definition);
    return instances.entrySet().stream()
        .filter(e -> testAppl(applicationData, e.getKey(), applicationId))
        .map(e ->
            readPersistenceInfo(
                e.getKey(), e.getValue(), tasks(e.getKey()), status.get(e.getKey())));
  }

  private boolean testAppl(Map<String, A> applicationData, String key, String applicationId) {
    A item = applicationData.get(key);
    return item == null || unmarshallApplicationId(item).equals(applicationId);
  }

  @Override
  public Optional<PersistenceWorkflowInfo> readWorkflowInfo(
      WorkflowDefinition definition, String key) {
    Map<String, V> instances = instanceData(definition);
    return instances.containsKey(key)
        ? Optional.of(
            readPersistenceInfo(key, instances.get(key), tasks(key), status(definition).get(key)))
        : Optional.empty();
  }

  @Override
  public void writeStatus(WorkflowContextData workflowContext, WorkflowStatus status) {
    status(workflowContext.definition()).put(key(workflowContext), marshallStatus(status));
  }

  @Override
  public void removeProcessInstance(WorkflowContextData workflowContext) {
    String key = key(workflowContext);
    WorkflowDefinitionData definition = workflowContext.definition();
    instanceData(definition).remove(key);
    clearStatus(definition, key);
    removeTasks(key);
  }

  @Override
  public void clearStatus(WorkflowContextData workflowContext) {
    clearStatus(workflowContext.definition(), key(workflowContext));
  }

  @Override
  public void retrieveEvents(Map<String, Collection<CloudEvent>> events) {
    events
        .entrySet()
        .forEach(e -> {
          String regId = e.getKey();
          Collection<CloudEvent> ces = e.getValue();
          Map<String, P> processedCes = processedCloudEvents(regId);
          cloudEvents(regId).values().stream()
              .map(this::unmarshallCloudEvent)
              .filter(ce -> !processedCes.containsKey(ce.getId()))
              .forEach(ces::add);
        });
  }

  @Override
  public void storeEvent(String regId, CloudEvent event) {
    cloudEvents(regId).put(event.getId(), marshallCloudEvent(event));
  }

  @Override
  public void markAsProcessed(Map<String, Collection<String>> regCeIds) {
    regCeIds.forEach((k, v) -> {
      Map<String, P> processed = processedCloudEvents(k);
      v.forEach(id -> processed.put(id, processedValue()));
    });
  }

  @Override
  public void clearProcessed(Set<String> ids) {
    ids.forEach(this::deleteProcessed);
  }

  public void removeCloudEvents(Map<String, Collection<String>> ids) {
    ids.forEach((k, v) -> {
      Map<String, C> events = cloudEvents(k);
      v.forEach(events::remove);
    });
  }

  private void clearStatus(WorkflowDefinitionData definition, String key) {
    status(definition).remove(key);
  }

  protected PersistenceWorkflowInfo readPersistenceInfo(
      String instanceId, V instanceData, Map<String, T> tasksData, S status) {
    PersistenceInstanceInfo instanceInfo = unmarshallInstanceInfo(instanceId, instanceData);
    return new PersistenceWorkflowInfo(
        instanceId,
        instanceInfo.startedAt(),
        instanceInfo.input(),
        status == null ? null : unmarshallStatus(status),
        tasksData.entrySet().stream()
            .collect(
                Collectors.toMap(
                    Entry::getKey, entry -> unmarshallTaskInfo(instanceId, entry.getValue()))),
        instanceInfo.metadata());
  }

  private String key(WorkflowContextData workflowContext) {
    return workflowContext.instanceData().id();
  }

  protected abstract Map<String, A> applicationData();

  protected abstract Map<String, V> instanceData(WorkflowDefinitionData definition);

  protected abstract Map<String, S> status(WorkflowDefinitionData definition);

  protected abstract Map<String, T> tasks(String instanceId);

  protected abstract Map<String, C> cloudEvents(String regId);

  protected abstract Map<String, P> processedCloudEvents(String regId);

  protected abstract C marshallCloudEvent(CloudEvent event);

  protected abstract CloudEvent unmarshallCloudEvent(C eventData);

  protected abstract P processedValue();

  protected abstract V marshallInstance(WorkflowInstanceData instance);

  protected abstract T marshallTaskCompleted(
      WorkflowContextData workflowContext, TaskContext taskContext);

  protected abstract T marshallTaskRetried(
      WorkflowContextData workflowContext, TaskContext taskContext);

  protected abstract A marshallApplicationId(String id);

  protected abstract S marshallStatus(WorkflowStatus status);

  protected abstract PersistenceTaskInfo unmarshallTaskInfo(String instanceId, T taskData);

  protected abstract PersistenceInstanceInfo unmarshallInstanceInfo(
      String instanceId, V instanceData);

  protected abstract WorkflowStatus unmarshallStatus(S statusData);

  protected abstract String unmarshallApplicationId(A a);

  protected abstract void removeTasks(String key);

  protected abstract void deleteProcessed(String regId);
}
