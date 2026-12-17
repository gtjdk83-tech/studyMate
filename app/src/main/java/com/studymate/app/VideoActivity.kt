package com.studymate.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity

/** 최근 기록에서 누른 공부 타임랩스 영상을 앱 안에서 재생 */
class VideoActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_video)

        val uri: Uri = intent.data ?: run { finish(); return }
        findViewById<TextView>(R.id.tvVideoTitle).text =
            intent.getStringExtra(EXTRA_TITLE) ?: "공부 타임랩스"

        val vv = findViewById<VideoView>(R.id.videoView)
        val mc = MediaController(this)
        mc.setAnchorView(vv)
        vv.setMediaController(mc)
        vv.setVideoURI(uri)
        vv.setOnPreparedListener { vv.start() }
        vv.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "영상을 찾을 수 없어요. 갤러리에서 지웠을 수 있어요.", Toast.LENGTH_LONG).show()
            finish()
            true
        }

        findViewById<Button>(R.id.btnClose).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnShareVideo).setOnClickListener {
            if (uri.scheme != "content") {
                Toast.makeText(this, "갤러리 앱에서 Movies/StudyMate 폴더의 영상을 공유해 주세요", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val send = Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "영상 공유하기"))
        }
    }

    companion object {
        const val EXTRA_TITLE = "title"
    }
}
