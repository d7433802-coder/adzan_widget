package id.ryu.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "Tekan lama layar utama, pilih Widget, lalu pilih Adzan & Hujan."
            textSize = 18f
            setPadding(48, 96, 48, 48)
        })
        sendBroadcast(Intent(this, AdzanWidget::class.java).setAction(AdzanWidget.REFRESH))
    }
}
