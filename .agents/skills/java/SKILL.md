---
name: java
description: Patterns to keep in mind when working in Java.
---

# Java patterns

## Project

Key technologies used are Java 21 and Maven 3.9. If you think a dependency is missing, ask the Master whether you should
add to the [pom](pom.xml). Other specific info on dependencies used will be passed to you as skills.

## Classes

Classes should be uniquely named across the project. Class names should contain their scope and their functionality.

### Field names

Class fields should be named after what they represent. Context that is already passed via the class name should not be
added to the field name (e.g. for `SyncEvent` class with `SyncEventStatus` field, the field should be named `status`).

### Mapping

Keep object-to-object mapping in dedicated Mapper classes. Models should not contain mapping factories for other models.

## Imports

Never import nested classes, as their names do not explicitly identify them. Import only top level class and reach
nested classes via them. This applies to both java classes of any kind (classes, records, enums...). Example: instead of
importing `SyncEvent.Change` and using `Change` in code, import `SyncEvent` and use `SyncEvent.Change` in code.

### Static imports

Import static methods and fields only when they are well-known (e.g. `Optional.ofNullable` or `Objects.equals`) or have
names that are specific (like `checkObjectNameMatchesPattern` - a method named `verify` is not specific).

## Concurrency

For independent writes, key Java locks by the individual item ID. Avoid repository-wide or
parent-resource locks while processing an item, including shared parent locks and locks held
while streaming content. Coordinate operations that change shared state at the boundary where
that state is changed.

## Variables

Do not use `var` shorthands, always write class names. Avoid reassigning variables unless some rare cases where loops
need to update cursor / indexes.

### Variable naming

When only one variable of a certain type exists, name it as the full type name, if it is a nested class, name it after
the whole nesting sequence e.g. `SyncEvent` variable becomes `syncEvent` and `SyncEvent.Change` becomes
`syncEventChange` also `UserService` becomes `userService`. For broadly used types add a qualifier at the begging like
`firstSyncEvent` and `lastSyncEvent` for `SyncEvent` or `syncEventId` for an `UUID`.

Basic types (`Integer`, `String`, `UUID`...) should be named after the concept they contain (e.g. `List<SyncEvent>` is
named `syncEvents`).

When naming a `Collection` name it as the plural of the name they contain. If it is a map, add `by{keyName}` to the end
of the variable name.

### Strings

Only strings used for error messages and logging should be unnamed. For any other strings used, they should either be
constants or final values tied to enum values.
