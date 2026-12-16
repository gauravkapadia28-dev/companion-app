INTENT (one PR; core with unit tests): stop records growing forever, so the app doesn't slow down over months.
1. Outreach.kt (~125-145, 169-176, 207): prune terminal openings (sent or dropped) older than 60 days. First keep what the pause,
   freshness, quota and recent-history rules need, either as aggregates (counts, last-answered time) or by keeping the newest N.
2. Loops.kt (~286-333): remove KEY_STORIES ids for stories that no longer exist, and persist when the set's contents change, not only its size.
3. LifeEngine illness-draw markers and any other per-date KV keys: verify that the audit fix in 3a pruned them; add pruning wherever missed.
4. Add one test per store simulating a year of use, checking that record counts stay bounded and behaviour is unchanged.
