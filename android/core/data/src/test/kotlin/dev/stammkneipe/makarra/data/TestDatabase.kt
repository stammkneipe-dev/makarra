package dev.stammkneipe.makarra.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider

internal fun inMemoryDatabase(): MakarraDatabase =
    Room
        .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MakarraDatabase::class.java)
        .build()
