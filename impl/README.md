[![Gitpod ready-to-code](https://img.shields.io/badge/Gitpod-ready--to--code-blue?logo=gitpod)](https://gitpod.io/#https://github.com/open-workflow-specification/sdk-java)

# Open Workflow Specification — Java SDK (Reference Implementation)

A lightweight, non-blocking, reactive **runtime** for the [Open Workflow](https://openworkflow.io/) specification. Use it to load, validate, and execute workflows written in YAML/JSON—or build them programmatically with our Fluent DSL.

---

## Contents

* [Features](#features)
* [Modules](#modules)
* [Installation](#installation)
* [Quick Start](#quick-start)
* [Detailed Walkthrough](#detailed-walkthrough)
* [Fluent Java DSL](#fluent-java-dsl)
* [Mermaid Diagrams](#mermaid-diagrams)
* [Lifecycle Events](#lifecycle-events)
* [Errors & Auth](#errors--auth)
* [Development](#development)
* [License](#license)

---

## Features

This reference implementation can run workflows consisting of:

**Tasks**

* `Switch`
* `Set`
* `Do`
* `Raise`
* `Listen`
* `Emit`
* `Fork`
* `For` / `ForEach`
* `Try` (with `Catch`/`Retry`)
* `Wait`
* `Call`
  * **HTTP**
    * Basic auth
    * Bearer auth
    * OAuth2 / OIDC auth
    * Digest auth (via Fluent DSL)
  * **OpenAPI**
  * **Function**
  * **gRPC**
  * **AsyncAPI** (publish and subscribe)
* `Run`
  * **Container**
  * **Script**
    * `Python`
    * `Javascript`
  * **Workflow** 
  * **Shell**

**Schema Validation**

* Input / Output validation

**Expressions**

* Input / Output / Export
* Special keywords: `runtime`, `workflow`, `task`, …

**Error Definitions**

* Standard & custom error types

**Lifecycle Events**

* `Pending`, `Started`, `Suspended`, `Faulted`, `Resumed`, `Cancelled`, `Completed`

---

## Modules

This SDK is modular by design—pull in only what you need:

* **openworkflow-impl-core**
  Workflow engine & core interfaces. Depends on generated types and CloudEvents SDK.


* **openworkflow-impl-jackson**
  👉 **Most users add this one.** Contains implementation of core features using Jackson library, like JQ expressions, JSON Schema validation, and CloudEvents (de)serialization. Internally, it is an aggregation of smaller modules:

     * **openworkflow-impl-jq** JQ expression implementation
     * **openworkflow-impl-model** Jackson model implementation and Jackson JWT converter for oauth2 calls.
     * **openworkflow-impl-validation** Schema validation implementation
     * **openworkflow-impl-lifecycle-events** Enable publication of lifecycle events as Json cloud events. 
     * **openworkflow-impl-function** Jackson Function support. 
     * **openworkflow-impl-json** Jackson common utilities shared by all modules in this list
     * **openworkflow-impl-cron** Cron parsing for workflow scheduled execution
     * **openworkflow-impl-openapi-jackson** Deserialization support of OpenAPI schemas using Jackson (required for OpenAPI call task to work)


Additionally, The OpenWokflow specification defines a set of [call task](https://github.com/open-workflow-specification/specification/blob/main/dsl-reference.md#call), which requires additional dependencies, with the exception of HTTP (see section below). You might add those ones needed depending on the feature you are using in your definition: 


  * **openworkflow-impl-grpc** gRPC support
  * **openworkflow-impl-script-python** Python support
  * **openworkflow-impl-script-js** Javascript support
  * **openworkflow-impl-container** Docker container support
  * **openworkflow-impl-a2a** A2A protocol support.   
  * **openworkflow-impl-asyncapi** AsyncAPI support. It requires a channel provider for the protocol used by the server (see section below)
  * **openworkflow-impl-asyncapi-kafka** Kafka channel provider for AsyncAPI

There are also companion modules/docs for:

* **Fluent DSL** (programmatic builder)
* **Mermaid** (diagramming workflows)


### AsyncAPI channel providers

AsyncAPI calls delegate the communication with the broker to an `AsyncApiChannelProvider`. 
The Kafka one supports the `kafka` protocol, with basic (SASL/PLAIN) and bearer or OAuth2 (SASL/OAUTHBEARER) authentication. 
It is registered in the application and must be closed by the caller:

```java
try (KafkaChannelProvider kafka = new KafkaChannelProvider(Map.of("group.id", "my-group"));
    WorkflowApplication app =
        WorkflowApplication.builder()
            .withAdditionalObject(
                AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER, (w, t) -> kafka)
            .build()) {
  // run workflows
}
```

Several providers can be registered together. The one that supports the protocol of the server is used:

```java
AsyncApiChannelProviders providers = AsyncApiChannelProviders.of(kafka, custom);
```

To control how Kafka clients are created, the threads being used, or how long to wait for subscriptions on close, use the builder:

```java
KafkaChannelProvider.builder()
    .withClientProperties(properties)
    .withClientFactory(factory)
    .withExecutor(executor)
    .withCloseTimeout(Duration.ofSeconds(10))
    .build();
```

`withCloseTimeout` limits how long `close()` waits for the active subscriptions to finish, 5 seconds by default.

The client properties accept any Kafka client property. Connections are not encrypted by default: to use TLS, set `security.protocol` to `SSL`, or to `SASL_SSL` if the call has authentication. If they are not configured, the `group.id` and `client.id` of consumers are taken from the [Kafka operation binding](https://github.com/asyncapi/bindings/blob/master/kafka/README.md#operation) of the AsyncAPI document, as long as it allows a single value; the binding does not affect producers. The `topic` of the channel binding is also honored, as well as the `key` of the message binding when the operation has a single message.

Providers for other protocols can read the server, channel, operation and message bindings of the document from `AsyncApiChannelInfo.bindings()`.

Without `group.id`, a subscription only receives messages published after it is established. With it, the subscription resumes after the last message processed by the group, with at-least-once delivery.

The next poll waits until the messages already received are processed, including their `foreach` tasks. If that takes longer than `max.poll.interval.ms` (5 minutes by default), Kafka removes the consumer from the group: the commit and the task fail, and the message is delivered again to the group. The interval covers all the messages returned by a poll, so for slow iterations increase it or reduce `max.poll.records` in the client properties.

### Http dependencies

For HTTP execution from another engine without workflow contexts, use the
[standalone HTTP client](../common/http/README.md). The existing workflow HTTP APIs
remain adapters over the same transports.

By default, the SDK reference implementation use `java.net.HttpRequest` to support Http/OpenAPI calls. Therefore, no dependency (besides the jackson modules described above) needs to be added for using Http Call task or downloading http resources.  

However, for further configuration of Http functionality, users might include the Jakarta based modules, which will allow customizing `jakarta.ws.rs.client.Client` in Jakarta EE environments. 

    * **openworkflow-impl-http-jakarta** HTTP `Call` task handler, based on JAX-RS client
    * **openworkflow-impl-http-jakarta-jackson** Optimized entity converter for Jackson model 
    
---

## Installation

### Maven

```xml
<!-- Core + Jackson (YAML, JQ, JSON Schema, CloudEvents) -->
<dependency>
  <groupId>cloud.openworkflow.sdk</groupId>
  <artifactId>openworkflow-impl-jackson</artifactId>
</dependency>

```

### Gradle (Kotlin/Groovy)

```gradle
implementation("cloud.openworkflow.sdk:openworkflow-impl-jackson")
```

> Requires **Java 21+**.

---

## Quick Start

We’ll run a simple workflow that performs an HTTP GET. See the full YAML in
[examples/simpleGet/src/main/resources/get.yaml]().

### Blocking execution

```java
try (WorkflowApplication appl = WorkflowApplication.builder().build()) {
  var output =
      appl.workflowDefinition(WorkflowReader.readWorkflowFromClasspath("get.yaml"))
          .instance(Map.of("petId", 10))
          .start()
          .join();
  logger.info("Workflow output is {}", output);
}
```

### Non-blocking execution

```java
try (WorkflowApplication appl = WorkflowApplication.builder().build()) {
  appl.workflowDefinition(WorkflowReader.readWorkflowFromClasspath("get.yaml"))
      .instance(Map.of("petId", 10))
      .start()
      .thenAccept(output -> logger.info("Workflow output is {}", output));
}
```

Example output:

```text
Workflow output is {"id":10,"category":{"id":10,"name":"string"},"name":"doggie",...}
```

Full examples:

* Blocking: [examples/simpleGet/src/main/java/cloud/openworkflow/sdk/impl/BlockingExample.java]()
* Non-blocking: [examples/simpleGet/src/main/java/cloud/openworkflow/sdk/impl/NotBlockingExample.java]()

---

## Event publish/subscribe example

We’ll coordinate two workflows—one **listens** for high temperatures and the other **emits** temperature events:

* `listen.yaml` waits for an event with `temperature > 38` (non-blocking)
* `emit.yaml` emits events using a workflow parameter

Create an application (customize thread pools, etc.). `WorkflowApplication` is `AutoCloseable`, so use try-with-resources:

```java
try (WorkflowApplication appl = WorkflowApplication.builder().build()) {
  WorkflowDefinition listen = appl.workflowDefinition(WorkflowReader.readWorkflowFromClasspath("listen.yaml"));
  WorkflowDefinition emit   = appl.workflowDefinition(WorkflowReader.readWorkflowFromClasspath("emit.yaml"));

  // Start the listener (non-blocking)
  listen.instance(Map.of())
        .start()
        .thenAccept(out -> logger.info("Waiting instance completed with {}", out));

  // Emit a low temperature (ignored)
  emit.instance(Map.of("temperature", 35)).start().join();

  // Emit a high temperature (completes the waiting workflow)
  emit.instance(Map.of("temperature", 39)).start().join();
}
```

You’ll see:

```
Waiting instance completed with [{"temperature":39}]
```

Source: `examples/events/src/main/java/events/EventExample.java`

---

## Workflow execution control

As shown in previous examples, to start a new workflow instance, first a [WorkflowInstance](https://github.com/open-workflow-specification/sdk-java/blob/main/impl/core/src/main/java/cloud/openworkflow/sdk/impl/WorkflowInstance.java) is created from a [WorkflowDefinition](https://github.com/open-workflow-specification/sdk-java/blob/main/impl/core/src/main/java/cloud/openworkflow/sdk/impl/WorkflowDefinition.java#L74), specifying the desired input, and then start method is invoked over it. Start method returns a CompletableFuture, which might be used to obtain the output, either synchronously or asynchronously.

Once started, and before it completes, a workflow instance execution can be suspended or cancelled. Once cancelled, a workflow instance is done, while a suspended one might be resumed. 

## Persistence 

Workflow progress might be recorded into DB. See [details](persistence/README.md)

## Fluent Java DSL

Prefer building workflows programmatically with type-safe builders and recipes?
👉 **Docs:** [https://github.com/open-workflow-specification/sdk-java/blob/main/fluent/README.md](https://github.com/open-workflow-specification/sdk-java/blob/main/fluent/README.md)

Highlights:

* Chainable builders for `Call HTTP`, `Listen/Emit`, `Try/Catch/Retry`, `Switch`, `Fork`, etc.
* Reusable “recipes” (e.g., `http().GET().acceptJSON().endpoint("${ ... }")`)
* Static helpers for auth (`basic(...)`, `bearer(...)`, `oidc(...)`, …) and standard error types.

---

## Mermaid Diagrams

Generate Mermaid diagrams for your workflows right from the SDK.
👉 **Docs:** [https://github.com/open-workflow-specification/sdk-java/blob/main/mermaid/README.md](https://github.com/open-workflow-specification/sdk-java/blob/main/mermaid/README.md)

Great for docs, PRs, and visual reviews.

---

## Lifecycle Events

Every workflow publishes CloudEvents you can subscribe to (in-memory or your own broker):

* `org.openworkflow.workflow.*` → `pending`, `started`, `suspended`, `faulted`, `resumed`, `cancelled`, `completed`
* `org.openworkflow.task.*` → `started`, `suspended`, `resumed`, `cancelled`, `completed`

See `impl` tests/examples for consuming and asserting on these events.

---

## Errors & Auth

**Errors**

* Raise standard errors with versioned URIs (e.g., `runtime`, `communication`, `timeout`, …) or custom ones.
* Fluent helpers (e.g., `serverError()`, `timeoutError()`) set both **type URI** and default **HTTP status**; override as needed.

**Authentication (HTTP Call)**

* Basic / Bearer / Digest
* OAuth2 / OpenID Connect (client credentials, etc.)
* Fluent helpers: `basic("user","pass")`, `bearer("token")`, `oidc(authority, grant, clientId, clientSecret)`, …

---

## Development

**Prereqs**

* Java 21+
* Maven (or Gradle)

**Build & Verify**

```bash
mvn -B clean verify
```

**Formatting & Lint (CI parity)**

```bash
mvn -B -DskipTests spotless:check checkstyle:check
```

**Run examples**

* See `examples/` directory for runnable samples.

---

## License

Apache License 2.0. See `LICENSE` for details.

---

*Questions or ideas? PRs and issues welcome!*
