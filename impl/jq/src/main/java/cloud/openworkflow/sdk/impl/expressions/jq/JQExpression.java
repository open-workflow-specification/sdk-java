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
package cloud.openworkflow.sdk.impl.expressions.jq;

import static cloud.openworkflow.sdk.impl.jackson.JsonUtils.modelToJson;

import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.expressions.ObjectExpression;
import cloud.openworkflow.sdk.impl.expressions.TaskDescriptor;
import cloud.openworkflow.sdk.impl.expressions.WorkflowDescriptor;
import cloud.openworkflow.sdk.impl.jackson.FunctionJsonNode;
import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.thisptr.jackson.jq.v2.core.Environment;
import net.thisptr.jackson.jq.v2.core.JsonQuery;
import net.thisptr.jackson.jq.v2.core.RuntimeBindings;
import net.thisptr.jackson.jq.v2.core.RuntimeBindings.Builder;
import net.thisptr.jackson.jq.v2.core.internal.env.EnvironmentImpl;
import net.thisptr.jackson.jq.v2.spi.exception.JsonQueryException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

public class JQExpression implements ObjectExpression {

  private final Environment<JsonNode> environment;
  private final String expr;
  private JsonQuery<JsonNode> query;
  private Set<String> variables;

  private static final String INPUT = "input";

  private static final String OUTPUT = "output";

  private static final String TASK = "task";

  private static final String AUTHORIZATION = "authorization";

  private static final String SECRET = "secret";

  private static final String CONTEXT = "context";

  private static final String RUNTIME = "runtime";

  private static final String WORKFLOW = "workflow";

  public JQExpression(Environment<JsonNode> environment, String expr) {
    this.environment = environment;
    this.expr = expr;
  }

  @Override
  public Object eval(WorkflowContext workflow, TaskContext task, WorkflowModel model) {
    JsonNodeOutput output = new JsonNodeOutput();
    JsonNode node = modelToJson(model);
    try {
      RuntimeBindings<JsonNode> bindings = bindings(workflow, task);
      Set<String> varNames = Set.copyOf(bindings.getVariables().keySet());
      if (query == null || !varNames.equals(variables)) {
        query = buildEnvironment(varNames).compile(expr);
        variables = varNames;
      }
      query.withRuntimeBindings(bindings).apply(node, output);
      return output.getResult();
    } catch (JsonQueryException e) {	
      if (e.getCause() instanceof WorkflowException wfe) {
    	  throw wfe;
      } else {
    	  WorkflowError.Builder builder = WorkflowError.expression().details(e.getMessage());
    	  if (task != null) {
    		  builder.instance(task.position().jsonPointer());
    	  }
    	  throw new WorkflowException(builder.build(), e);
      }
    }
  }

  private static class JsonNodeOutput implements Consumer<JsonNode> {
    private JsonNode result;
    private boolean arrayCreated;

    @Override
    public void accept(JsonNode out) throws JsonQueryException {
      if (this.result == null) {
        this.result = out;
      } else if (!arrayCreated) {
        ArrayNode newNode = JsonUtils.mapper().createArrayNode();
        newNode.add(this.result).add(out);
        this.result = newNode;
        arrayCreated = true;
      } else {
        ((ArrayNode) this.result).add(out);
      }
    }

    public JsonNode getResult() {
      return result;
    }
  }

  private RuntimeBindings<JsonNode> bindings(WorkflowContext workflow, TaskContext task) {
    Builder<JsonNode> builder = RuntimeBindings.<JsonNode>newBuilder();
    if (task != null) {
      builder.setVariable(INPUT, modelToJson(task.input()));
      builder.setVariable(OUTPUT, modelToJson(task.output()));
      builder.setVariable(TASK, () -> JsonUtils.fromValue(TaskDescriptor.of(task)));
      task.variables().forEach((k, v) -> builder.setVariable(k, JsonUtils.fromValue(v)));
      AuthorizationDescriptor auth = task.authorization();
      if (auth != null) {
        builder.setVariable(AUTHORIZATION, JsonUtils.fromValue(auth));
      }
    }
    if (workflow != null) {
      builder.setVariable(
          SECRET,
          new FunctionJsonNode(k -> {
            Map<String, Object> secret =
                workflow.definition().application().secretManager().secret(k);
            if (secret.isEmpty()) {
              throw new WorkflowException(WorkflowError.authorization().build());
            }
            return secret;
          }));
      builder.setVariable(CONTEXT, modelToJson(workflow.context()));
      builder.setVariable(
          RUNTIME,
          () ->
              JsonUtils.fromValue(
                  workflow.definition().application().runtimeDescriptorFactory().get()));
      builder.setVariable(WORKFLOW, () -> JsonUtils.fromValue(WorkflowDescriptor.of(workflow)));
    }
    return builder.build();
  }

  private Environment<JsonNode> buildEnvironment(Set<String> workflowVariables) {
    Set<String> variables = environment.getDeclaredVariables();
    if (variables.isEmpty()) {
      variables = workflowVariables;
    } else {
      variables = new HashSet<String>(variables);
      variables.addAll(workflowVariables);
    }
    return new EnvironmentImpl<JsonNode>(
        environment.getJsonProvider(),
        environment.getJqVersion(),
        environment.getModuleLoaders(),
        environment.getFunctionLoaders(),
        variables,
        environment.getDeclaredFunctions(),
        environment.getVariables(),
        environment.getFunctions(),
        environment.getJqFunctions(),
        environment.getConstants(),
        environment.getImportedModules());
  }
}
