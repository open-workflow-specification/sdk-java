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

import cloud.openworkflow.sdk.impl.expressions.ExpressionUtils;
import cloud.openworkflow.sdk.impl.expressions.ObjectExpression;
import cloud.openworkflow.sdk.impl.expressions.ObjectExpressionFactory;
import cloud.openworkflow.sdk.impl.jackson.JsonUtils;
import io.cloudevents.CloudEventData;
import io.cloudevents.jackson3.JsonCloudEventData;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import net.thisptr.jackson.jq.v2.core.version.Versions;
import net.thisptr.jackson.jq.v2.json.impl.jackson3.Jackson3JsonProvider;
import tools.jackson.databind.JsonNode;

public class JQExpressionFactory extends ObjectExpressionFactory {

  private final EnvironmentBuilder<JsonNode> environmentBuilder;
  private final Set<String> declaredVariables;

  public JQExpressionFactory() {
    this(() ->
        EnvironmentBuilder.withDefaultLoaders(
            new Jackson3JsonProvider(JsonUtils.mapper()), Versions.JQ_1_8_2));
  }

  public JQExpressionFactory(Supplier<EnvironmentBuilder<JsonNode>> builder) {
    this.environmentBuilder =
        Objects.requireNonNull(builder, "EnvironmentBuilder supplier must be not null").get();
    this.declaredVariables = new HashSet<>();
  }

  @Override
  public ObjectExpression buildExpression(String expression) {
    return new JQExpression(
        environmentBuilder, declaredVariables, ExpressionUtils.trimExpr(expression));
  }

  @Override
  protected boolean toBoolean(Object eval) {
    return JsonUtils.convertValue(eval, Boolean.class);
  }

  @Override
  protected String toString(Object eval) {
    return JsonUtils.convertValue(eval, String.class);
  }

  @Override
  protected CloudEventData toCloudEventData(Object eval) {
    return JsonCloudEventData.wrap(JsonUtils.fromValue(eval));
  }

  @Override
  protected OffsetDateTime toDate(Object eval) {
    return JsonUtils.toDate(JsonUtils.fromValue(eval))
        .orElseThrow(
            () -> new IllegalStateException("Cannot convert " + eval + " to OffseDateTime"));
  }

  @SuppressWarnings("unchecked")
  @Override
  protected Map<String, Object> toMap(Object eval) {
    return (Map<String, Object>) JsonUtils.toJavaValue(eval);
  }

  @Override
  protected Object toJavaObject(Object eval) {
    return JsonUtils.toJavaValue(eval);
  }

  @Override
  protected Collection<?> toCollection(Object obj) {
    return (Collection<?>) JsonUtils.toJavaValue(obj);
  }
}
