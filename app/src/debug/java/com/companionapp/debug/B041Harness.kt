package com.companionapp.debug

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.companionapp.CompanionApp

/** Seeds only. All launches under measurement go through MainActivity. */
class B041HarnessActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fixture = intent.getStringExtra("fixture").orEmpty()
        val count = intent.getIntExtra("picks", -1)
        runCatching { B041Fixtures.seed(CompanionApp.instance, fixture, count) }
            .onSuccess { Log.i("B041", "seeded $fixture $count") }
            .onFailure { Log.e("B041", "Fixture refused", it) }
        finish()
    }
}
