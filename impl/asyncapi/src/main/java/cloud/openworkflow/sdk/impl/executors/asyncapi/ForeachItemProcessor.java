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
package cloud.openworkflow.sdk.impl.executors.asyncapi;

import static cloud.openworkflow.sdk.impl.WorkflowUtils.buildWorkflowFilter;
import static cloud.openworkflow.sdk.impl.WorkflowUtils.getSchemaValidator;
import static cloud.openworkflow.sdk.impl.WorkflowUtils.validationError;

import cloud.openworkflow.sdk.api.types.Export;
import cloud.openworkflow.sdk.api.types.Output;
import cloud.openworkflow.sdk.api.types.SchemaUnion;
import cloud.openworkflow.sdk.api.types.SubscriptionIterator;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowFilter;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.schema.SchemaValidator;
import java.util.Optional;

record ForeachItemProcessor(
    Optional<WorkflowFilter> outputFilter,
    Optional<SchemaValidator> outputValidator,
    Optional<WorkflowFilter> exportFilter,
    Optional<SchemaValidator> exportValidator) {

  static ForeachItemProcessor from(WorkflowDefinition definition, SubscriptionIterator foreach) {
    WorkflowApplication application = definition.application();
    Optional<Output> output = Optional.ofNullable(foreach).map(SubscriptionIterator::getOutput);
    Optional<Export> export = Optional.ofNullable(foreach).map(SubscriptionIterator::getExport);
    return new ForeachItemProcessor(
        output.flatMap(o -> buildWorkflowFilter(application, o.getAs())),
        output.flatMap(o -> schemaValidator(definition, o.getSchema())),
        export.flatMap(e -> buildWorkflowFilter(application, e.getAs())),
        export.flatMap(e -> schemaValidator(definition, e.getSchema())));
  }

  private static Optional<SchemaValidator> schemaValidator(
      WorkflowDefinition definition, SchemaUnion schema) {
    return getSchemaValidator(
        definition.application().validatorFactory(), definition.resourceLoader(), schema);
  }

  WorkflowModel process(
      WorkflowContext workflowContext, TaskContext taskContext, WorkflowModel item) {
    taskContext.rawOutput(item);
    outputFilter.ifPresent(f -> taskContext.output(f.apply(workflowContext, taskContext, item)));
    outputValidator.ifPresent(v -> validationError(v.validate(taskContext.output()), taskContext));
    exportFilter.ifPresent(f ->
        workflowContext.context(f.apply(workflowContext, taskContext, workflowContext.context())));
    exportValidator.ifPresent(
        v -> validationError(v.validate(workflowContext.context()), taskContext));
    return taskContext.output();
  }
}
