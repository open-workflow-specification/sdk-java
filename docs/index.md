---
title: Java SDK
description: Load, validate and run Open Workflow definitions on the JVM with the Java SDK.
---

The Java SDK provides the Java API for the [Open Workflow Specification](https://github.com/open-workflow-specification/specification). With it, you can:

- Read workflow definitions written in YAML or JSON, and write them back.
- Run workflows with the reference implementation, a non-blocking runtime.
- Build workflows in code with the fluent DSL.
- Reuse the SDK's execution components to build your own runtime.

## Install

The SDK requires Java 21 or later. Most projects only need the `openworkflow-impl-jackson` module:

```xml
<dependency>
  <groupId>cloud.openworkflow.sdk</groupId>
  <artifactId>openworkflow-impl-jackson</artifactId>
  <version>8.0.0-CR2</version>
</dependency>
```

With Gradle:

```kotlin
implementation("cloud.openworkflow.sdk:openworkflow-impl-jackson:8.0.0-CR2")
```

## Next steps

- Run your first workflow in the [getting started tutorial](tutorials/getting-started.md).
- Pick the modules your workflows need in the [modules reference](reference/modules.md).
- Browse the [source code and examples](https://github.com/open-workflow-specification/sdk-java) on GitHub.
