package nethical.digipaws.ui.activity

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class AdminPolicyComplianceActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // This is the "handshake" with the system to confirm
        // that your app is ready to be the Device Owner.
        setResult(Activity.RESULT_OK)
        finish()
    }
}