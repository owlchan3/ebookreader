---
name: room-migration
description: >-
  Guides safe Room database schema changes, explicit Migration authoring, schema JSON export, and BackupManager compatibility checks in EBookReader.
  Use this skill whenever adding, modifying, or removing Room entities, columns, indices, or DAOs under data/local/.
---

# Room Database Migration SOP

Read `docs/database-guide.md` before changing any `@Entity` or `AppDatabase.kt`.

## Steps

1. **Audit Blast Radius**
   - Identify every affected `@Entity`, DAO, `EntityMappers.kt` mapping, Domain model, and Repository.
   - Check whether `BackupManager.kt` needs updates (e.g. new files/directories or SharedPreferences).

2. **Increment Version & Write Explicit Migration**
   - Never rely on `fallbackToDestructiveMigration` for v5+ user data.
   - Increment `@Database(version = N + 1)` in `app/src/main/java/com/ebookreader/data/local/AppDatabase.kt`.
   - Add `val MIGRATION_N_N1 = object : Migration(N, N + 1)` and register it in `.addMigrations(...)`.
   - Match Room's exact schema expectations: column types (`INTEGER`/`TEXT`/`REAL`/`BLOB`), `NOT NULL`, `DEFAULT` values on `ALTER TABLE`, `FOREIGN KEY ... ON DELETE CASCADE`, and exact `CREATE [UNIQUE] INDEX` names.

3. **Export & Verify Schema JSON**
   - Keep `exportSchema = true` in `AppDatabase.kt`.
   - Run `.\gradlew.bat :app:kspDebugKotlin --console=plain`.
   - Inspect the newly generated JSON under `app/schemas/com.ebookreader.data.local.AppDatabase/<version>.json` and compare it line-by-line against your `MIGRATION_N_N1` SQL statements.

4. **Test & Commit Atomically**
   - Update `EntityMappersTest` (and any affected unit tests) and run `.\gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin --console=plain`.
   - Update `docs/database-guide.md` if tables or backup rules changed.
   - Commit the schema JSON together with the entity and migration code.
