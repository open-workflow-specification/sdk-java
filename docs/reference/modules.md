---
title: Modules
description: The Maven modules of the Java SDK and when to add each one.
order: 1
---

All modules share the `cloud.openworkflow.sdk` group ID and the same version. Add only the ones your workflows need.

## Runtime

| Module | Add it when |
| --- | --- |
| `openworkflow-impl-jackson` | You run workflows. Most projects need only this one: it brings the engine, JQ expressions, JSON Schema validation, CloudEvents support and HTTP calls. |
| `openworkflow-impl-core` | You build your own runtime on top of the engine and its interfaces. |

`openworkflow-impl-jackson` aggregates these smaller modules:

| Module | Provides |
| --- | --- |
| `openworkflow-impl-jq` | JQ expressions |
| `openworkflow-impl-model` | Jackson model and the JWT converter for OAuth2 calls |
| `openworkflow-impl-validation` | Input and output schema validation |
| `openworkflow-impl-lifecycle-events` | Lifecycle events published as JSON CloudEvents |
| `openworkflow-impl-function` | Function calls with Jackson |
| `openworkflow-impl-json` | Jackson utilities shared by the modules above |
| `openworkflow-impl-cron` | Cron parsing for scheduled workflows |
| `openworkflow-impl-openapi-jackson` | OpenAPI schema parsing, needed by OpenAPI call tasks |

## Optional tasks

HTTP calls work without extra modules. Other call and run tasks need their own module:

| Module | Supports |
| --- | --- |
| `openworkflow-impl-grpc` | gRPC calls |
| `openworkflow-impl-script-python` | Python scripts |
| `openworkflow-impl-script-js` | JavaScript scripts |
| `openworkflow-impl-container` | Docker containers |
| `openworkflow-impl-a2a` | The A2A protocol |
| `openworkflow-impl-http-jakarta` | HTTP calls through a customizable JAX-RS client, for Jakarta EE |
| `openworkflow-impl-http-jakarta-jackson` | A Jackson entity converter for the JAX-RS client |

## Related

The SDK also ships a fluent DSL for building workflows in code, and a module that renders workflows as Mermaid diagrams. See the [reference implementation README](https://github.com/open-workflow-specification/sdk-java/blob/main/impl/README.md) for details.

To run your first workflow, follow the [getting started tutorial](../tutorials/getting-started.md).
