INTENT (one PR; core with unit tests; app SqliteStore exact, because it only compiles on CI):
1. Safe IDs. Life.kt (~253-256) and Shaping.kt (~52-56) allocate ids by read, increment and write. Add one atomic
   `Store.nextId(counterKey): Long` (synchronized in InMemoryStore, a single transaction in SqliteStore) and use it in both places
   and anywhere else that follows the same pattern (grep for it).
2. All-or-nothing saves. Add `Store.transaction { }` (SQLite transaction; InMemoryStore runs it under its lock and snapshots/restores
   on exception). Use it for Evolution's Tx (~946-983), so a card edit and its undo record are saved together or not at all.
   Also use it for Sync's commit, rollback and outcome updates (~151-215), and for Loops' bulk source deletion (~489-494).
3. Tests: concurrent nextId calls never collide; an exception inside a transaction leaves the store unchanged.
