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
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.thisptr.jackson.jq.v2.core.Environment;
import net.thisptr.jackson.jq.v2.core.EnvironmentBuilder;
import net.thisptr.jackson.jq.v2.core.version.Versions;
import net.thisptr.jackson.jq.v2.json.impl.jackson3.Jackson3JsonProvider;
import net.thisptr.jackson.jq.v2.spi.exception.JsonQueryException;
import tools.jackson.databind.JsonNode;

public class JQExpressionFactory extends ObjectExpressionFactory {

  private final Environment<JsonNode> environment;

  public JQExpressionFactory() {
    this(new DefaultScopeSupplier());
  }

  public JQExpressionFactory(Supplier<Environment<JsonNode>> scopeSupplier) {
    this.environment =
        Objects.requireNonNull(scopeSupplier, "scopeSupplier must be not null").get();
  }

  private static class DefaultScopeSupplier implements Supplier<Environment<JsonNode>> {
    private static class DefaultScope {
      private static Environment<JsonNode> environment;

      static {
        environment =
            EnvironmentBuilder.withDefaultLoaders(
                    new Jackson3JsonProvider(JsonUtils.mapper()), Versions.JQ_1_8_2)
                .build();
      }
    }

    @Override
    public Environment<JsonNode> get() {
      return DefaultScope.environment;
    }
  }

  @Override
  public ObjectExpression buildExpression(String expression) {
    try {
      return new JQExpression(environment, ExpressionUtils.trimExpr(expression));
    } catch (JsonQueryException e) {
      throw new IllegalArgumentException(e);
    }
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
