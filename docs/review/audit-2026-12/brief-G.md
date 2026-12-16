INTENT (one PR; core with unit tests): in Evolution.kt (~869-872), undo restores the whole old character card, which wipes out later
unrelated edits. Record the before/after values of only the fields a change touched. Undo restores just those fields, and only if each
still holds the "after" value. If one was changed since, skip that field and report it in the undo result, so the UI can say
"kept your later edit to X". Migrate existing undo records gracefully (old whole-card records keep working, but only for fields that
differ). Also: applyProposal() applies only eligible proposals, exactly once; one failing proposal does not abort the batch.
