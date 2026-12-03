package com.mobile.ecosnap.ui.map

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.mobile.ecosnap.R

/**
 * Activity độc lập để mở bản đồ từ các màn hình khác (vd. màn hình kết quả quét rác
 * truyền vào `categoryCode` để lọc sẵn điểm thu gom phù hợp).
 */
class CollectionMapActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_collection_map)

        val container = findViewById<android.view.View>(R.id.mapFragmentContainer)
        ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        if (savedInstanceState == null) {
            val initialCategory = intent.getStringExtra(EXTRA_CATEGORY_CODE)
            supportFragmentManager.beginTransaction()
                .replace(
                    R.id.mapFragmentContainer,
                    CollectionMapFragment.newInstance(
                        initialCategoryCode = initialCategory,
                        showBackButton = true
                    )
                )
                .commit()
        }
    }

    companion object {
        const val EXTRA_CATEGORY_CODE = "extra_category_code"

        fun createIntent(context: Context, categoryCode: String? = null): Intent {
            return Intent(context, CollectionMapActivity::class.java).apply {
                if (!categoryCode.isNullOrBlank()) {
                    putExtra(EXTRA_CATEGORY_CODE, categoryCode)
                }
            }
        }
    }
}
