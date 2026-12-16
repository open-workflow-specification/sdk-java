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

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DefaultCorrelationValueStorage implements CorrelationValueStorage {

  private Map<String, Object> appCorrelations = new ConcurrentHashMap<>();

  @Override
  public Object get(
      String correlationKey, Object eventValue, WorkflowContext workflow, TaskContext task) {
    Object firstValue =
        workflow != null
            ? workflow.correlations().putIfAbsent(correlationKey, eventValue)
            : appCorrelations.putIfAbsent(correlationKey, eventValue);
    return firstValue == null ? eventValue : firstValue;
  }
}
