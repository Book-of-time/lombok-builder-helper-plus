# Lombok Builder Helper

Displays an error when non-null fields have *not* been included in calls to a Lombok **@Builder**.

On error, this plugin will provide a quick-fix that will add all non-null fields to the builder call. 

The inspection settings can be modified in Settings | Editor | Inspections under the
name 'Lombok builder is missing non-null fields'

***Note: This plugin only works with the annotations provided by Lombok, Jetbrains, javax and JSpecify***

JSpecify support: fields declared in a `@NullMarked` package or class (including nested scopes) are implicitly
non-null and must be set on the builder unless they carry an explicit `@Nullable` annotation or a
`@Builder.Default` value. `@NullUnmarked` scopes are honored as well.

<p align="center"><img src="https://i.imgur.com/vqfVZYa.gif" alt="demo" style="width: auto;height: auto;max-width: 90%; max-height: 90%;"></p>
