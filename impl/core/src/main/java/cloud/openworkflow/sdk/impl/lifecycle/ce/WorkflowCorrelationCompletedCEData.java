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
package cloud.openworkflow.sdk.impl.lifecycle.ce;

import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCorrelationCompletedEvent;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;

public class WorkflowCorrelationCompletedCEData extends WorkflowCEData {
  private OffsetDateTime completedAt;
  private Map<String, Object> correlationKeys;

  public WorkflowCorrelationCompletedCEData(WorkflowCorrelationCompletedEvent ev) {
    super(ev);
    this.completedAt = ev.eventDate();
    this.correlationKeys = ev.correlation();
  }

  public WorkflowCorrelationCompletedCEData(
      String name,
      WorkflowDefinitionCEData definition,
      OffsetDateTime time,
      Map<String, Object> correlationKeys) {
    super(name, definition);
    this.completedAt = time;
    this.correlationKeys = correlationKeys;
  }

  public WorkflowCorrelationCompletedCEData() {}

  public OffsetDateTime completedAt() {
    return completedAt;
  }

  public OffsetDateTime getCompletedAt() {
    return completedAt;
  }

  public Map<String, Object> correlationKeys() {
    return correlationKeys;
  }

  public Map<String, Object> getCorrelationKeys() {
    return correlationKeys;
  }

  @Override
  public String toString() {
    return "WorkflowCorrelationCompletedCEData [completedAt="
        + completedAt
        + ", correlationKeys="
        + correlationKeys
        + ", getName()="
        + name()
        + ", getDefinition()="
        + definition()
        + "]";
  }

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = super.hashCode();
    result = prime * result + Objects.hash(completedAt, correlationKeys);
    return result;
  }

  @Override
  public boolean equals(Object obj) {
    return this == obj
        || super.equals(obj)
            && obj instanceof WorkflowCorrelationCompletedCEData other
            && Objects.equals(completedAt, other.completedAt)
            && Objects.equals(correlationKeys, other.correlationKeys);
  }
}
