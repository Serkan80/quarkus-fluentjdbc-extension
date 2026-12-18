# Architectural decisions

## Only `ObjectMappers.forClass`, reflection free, for records and regular classes

`objectMappers.forClass(X.class)` is the only mapping API of the extension. It maps records and regular classes (POJO's) without
reflection at runtime. This supersedes two earlier decisions: `RecordMapper` (`new RecordMapper<>(X.class)`, records only) and the
record prologue in `ObjectMappers.forClass`. `RecordMapper` and `columnNames()` are removed.

How it works:
- `ObjectMapperCallSites` scans (ASM) the application classes for `forClass(X.class)`, with a class literal directly before the invoke.
- `ObjectMapperGenerator` (Gizmo 2) generates one `X$$FluentJdbcMapper` per class, implementing `GeneratedMapper`. It reads the columns
  with the extractors of the `ObjectMappers` instance and calls the canonical constructor (record) or the no-arg constructor and sets
  the fields (class). The rules replicate FluentJdbc 1.8.3 (`ObjectMapper`): inherited fields, `wasNull` handling, `Optional`,
  field and column names compared through the same converter.
- `FieldAccessTransformer` removes `final` on instance fields and opens private fields and constructors to the generated mapper (package
  private in the same package, public otherwise), so the generated code can set them without reflection.
- `ObjectMappersTransformer` replaces the body of `ObjectMappers.forClass(Class)` with a call to `GeneratedMappers.forClass(...)`, which looks
  the generated mapper up in `MapperRegistry` and caches the result per `ObjectMappers` instance. This also works for a user's own `@Produces ObjectMappers`.
- Static-init services register the generated mappers before Arc starts and unregister them on shutdown.
- `ObjectMappersProducer` is a `@Reserve @Priority(0)` producer built from `quarkus.fluentjdbc.object-mappers.ignored-characters` (default `_`), the
  characters removed from field and column names before they are compared.

Alternatives that were rejected:
- Keeping `RecordMapper` next to `forClass`: two APIs for the same thing; one is simpler for users.
- An annotation per class: the usage in code already says which classes are mapped.
- A `@DefaultBean` subtype or wrapper of `ObjectMappers`: impossible (private constructor, no interface) and it would not apply to a user's `@Produces`.
- A reflective fallback for a dynamic `Class`: it would make the "reflection free" guarantee conditional (and break native mode silently).

Consequences:
- The class must be a class literal in the application. A dynamic `Class` fails at runtime with an `IllegalArgumentException` that mentions
  "class literal"; there is no fallback to reflection. Build errors: private record/enclosing class/constructor, interface, enum, abstract class,
  no no-arg constructor, superclass outside the index or inaccessible.
- Missing columns leave a field untouched (POJO) or give `null`/`0`/`Optional.empty()` (record), as FluentJdbc does for POJO's.
- Types without a FluentJdbc extractor (`byte`, `char`, enums, `UUID`, `OffsetDateTime`) are read with `getObject` and a cast; otherwise the
  user registers an extractor in an own `ObjectMappers`. This is less than the old `RecordMapper` supported.
- The transformations depend on FluentJdbc 1.8.3 internals (`ObjectMappers.forClass`, the `mappers` field); re-check on upgrade.

## Quarkus 4 services instead of recorders

Quarkus 4 deprecates `@Record`, `@Recorder` and their recorder context APIs. Initialization uses `ServiceRegistrar`, with
explicit lifecycle dependencies rather than recorder proxies:
- FluentJdbc is a runtime service that requires `ArcContainer` and starts after the data phase. The synthetic singleton bean
  reads its service value, preserving datasource, configuration and custom handler/listener/parameter-setter lookup.
- Each generated mapper has a static-init service ordered before Arc, making mapping available during bean initialization.
  `StartContext.onStop` unregisters only that service's mapper, so stopping an old registration cannot remove a replacement.
- Mapper classes do not exist in the deployment classloader. A captured `DynamicConstantDesc` describes their constructor;
  Quarkus emits it as a JVM dynamic constant in the runtime service action. This constructs the generated mapper without
  reflective constructor lookup or a deprecated recorder bridge.
- The full `GeneratedClassGizmo2Adaptor` constructor forwards generated classes, resources, service providers and constant
  bootstraps, retaining the native-image metadata.

The runtime helper classes retain their existing names, but no longer use recorder annotations or `RuntimeValue` wrappers.
