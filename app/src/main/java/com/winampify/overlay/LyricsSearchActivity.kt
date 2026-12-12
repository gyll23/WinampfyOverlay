package com.winampify.overlay

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class LyricsSearchActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lyrics_search)

        val etArtist = findViewById<EditText>(R.id.etSearchArtist)
        val etTitle = findViewById<EditText>(R.id.etSearchTitle)

        val initialArtist = intent.getStringExtra("artist") ?: ""
        val initialTitle = intent.getStringExtra("title") ?: ""

        etArtist.setText(if (initialArtist.startsWith("Spotify")) "" else initialArtist)
        etTitle.setText(if (initialTitle.startsWith("Putar lagu")) "" else LyricsFetcher.cleanTitle(initialTitle))

        findViewById<Button>(R.id.btnCancelSearch).setOnClickListener {
            finish()
        }

        findViewById<Button>(R.id.btnSubmitSearch).setOnClickListener {
            val artist = etArtist.text.toString().trim()
            val title = etTitle.text.toString().trim()
            if (title.isEmpty() && artist.isEmpty()) {
                Toast.makeText(this, "Isi artis atau judul lagu dulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            WinampStateBus.requestCustomLyricsSearch(artist, title)
            finish()
        }
    }
}
