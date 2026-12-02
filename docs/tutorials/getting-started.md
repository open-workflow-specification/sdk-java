---
title: Getting started
description: Run your first workflow with the Java SDK.
---

## setup

You need Java 21 or later and Maven. Add the reference implementation to your `pom.xml`:

```xml
<dependency>
  <groupId>cloud.openworkflow.sdk</groupId>
  <artifactId>openworkflow-impl-jackson</artifactId>
  <version>8.0.0-CR2</version>
</dependency>
```

Then place `get-pet.yaml` in `src/main/resources`, so it is on the classpath.

## run

Create a `WorkflowApplication`, load the definition from the classpath and start an instance with its input. `start()` returns a `CompletableFuture`; `join()` waits for the output:

```java
import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import java.io.IOException;
import java.util.Map;

public class GetPet {

  public static void main(String[] args) throws IOException {
    try (WorkflowApplication app = WorkflowApplication.builder().build()) {
      var output =
          app.workflowDefinition(WorkflowReader.readWorkflowFromClasspath("get-pet.yaml"))
              .instance(Map.of("petId", 1))
              .start()
              .join();
      System.out.println(output);
    }
  }
}
```

`WorkflowApplication` is `AutoCloseable`, so the try-with-resources block releases its threads when you are done. To learn which modules add other task types, see the [modules reference](../reference/modules.md).
