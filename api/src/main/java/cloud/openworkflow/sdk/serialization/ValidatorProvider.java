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
package cloud.openworkflow.sdk.serialization;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.ServiceLoader;

/**
 * Resolves, once and lazily, the {@link Validator} used to validate workflow definitions during
 * deserialization: the one supplied by the highest priority {@link WorkflowValidatorFactory} found
 * through {@link ServiceLoader}, or the default validator built through {@link
 * Validation#buildDefaultValidatorFactory()} when none is registered.
 */
final class ValidatorProvider {

  static Validator validator() {
    return ValidatorHolder.validator;
  }

  static Validator loadValidator() {
    return ServiceLoader.load(WorkflowValidatorFactory.class).stream()
        .map(ServiceLoader.Provider::get)
        .sorted()
        .findFirst()
        .map(WorkflowValidatorFactory::get)
        .orElseGet(() -> DefaultValidatorHolder.validator);
  }

  private static class ValidatorHolder {
    private static final Validator validator = loadValidator();
  }

  /** Builds the default validator only when no factory is registered. */
  private static class DefaultValidatorHolder {
    private static final Validator validator =
        Validation.buildDefaultValidatorFactory().getValidator();
  }

  private ValidatorProvider() {}
}
