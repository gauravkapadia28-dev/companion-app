package com.companionapp.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** What a screen reader says for a control whose own words don't say which thing it acts on. */
internal fun Modifier.spoken(label: String): Modifier = semantics { contentDescription = label }
