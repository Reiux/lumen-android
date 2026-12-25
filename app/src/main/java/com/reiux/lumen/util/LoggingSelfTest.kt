package com.reiux.lumen.util

object LoggingSelfTest {

    fun run() {
        LumenLogger.i("Diagnostics") { "=== RUNNING LOGGING SELF-TEST ===" }

        val op1 = "upl_test001"
        LumenLogger.d("UploadEngine", opId = op1) { "File enqueued: path=/sdcard/DCIM/Camera/IMG_TEST_SUCCESS.jpg name=IMG_TEST_SUCCESS.jpg size=4194304bytes" }
        LumenLogger.d("UploadEngine", opId = op1) { "Worker #0 picked item file='IMG_TEST_SUCCESS.jpg' size=4194304B queueRemaining=1" }
        LumenLogger.d("UploadEngine", opId = op1) { "Hashing complete algorithm=SHA-1 bytes=4194304 durationMs=35 sha1=a1b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6q7r8s9t0" }
        LumenLogger.d("UploadEngine", opId = op1) { "Local cache MISS" }
        LumenLogger.d("UploadEngine", opId = op1) { "Remote dedup check START sha1=a1b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6q7r8s9t0" }
        LumenLogger.d("Network", opId = op1) { "[POST 200] https://photosdata-pa.googleapis.com/6439526531001121323/5084965799730810217 reqSize=56B respSize=0B duration=120ms" }
        LumenLogger.d("UploadEngine", opId = op1) { "Remote dedup MISS checkDurationMs=120" }
        LumenLogger.d("UploadEngine", opId = op1) { "Requesting upload token attempt=1/3 size=4194304B" }
        LumenLogger.d("Network", opId = op1) { "[POST 200] https://photos.googleapis.com/data/upload/uploadmedia/interactive reqSize=42B respSize=108B duration=145ms" }
        LumenLogger.d("UploadEngine", opId = op1) { "Upload token acquired successfully" }
        LumenLogger.i("UploadEngine", opId = op1) { "Streaming binary bytes (4194304 bytes)..." }
        LumenLogger.v("UploadEngine", opId = op1) { "Bytes streamed: 10% (419430/4194304 bytes) speed=4.8 MB/s elapsed=0.1s" }
        LumenLogger.v("UploadEngine", opId = op1) { "Bytes streamed: 50% (2097152/4194304 bytes) speed=5.2 MB/s elapsed=0.4s" }
        LumenLogger.v("UploadEngine", opId = op1) { "Bytes streamed: 100% (4194304/4194304 bytes) speed=5.5 MB/s elapsed=0.8s" }
        LumenLogger.d("Network", opId = op1) { "[POST 200] https://photos.googleapis.com/data/upload/uploadmedia/interactive?upload_id=test_tok reqSize=4194304B respSize=64B duration=800ms" }
        LumenLogger.d("UploadEngine", opId = op1) { "Commit request START fileName='IMG_TEST_SUCCESS.jpg' storageSaver=true useQuota=false" }
        LumenLogger.d("Network", opId = op1) { "[POST 200] https://photosdata-pa.googleapis.com/6439526531001121323/16538846908252377752 reqSize=230B respSize=180B duration=210ms" }
        LumenLogger.d("UploadEngine", opId = op1) { "Commit response SUCCESS mediaKey=AF1QipN3x_fake_key_998 durationMs=210" }
        LumenLogger.i("UploadEngine", opId = op1) { "Upload SUCCESS mediaKey=AF1QipN3x_fake_key_998 totalDurationMs=1320 attempts=1" }

        val op2 = "upl_test002"
        LumenLogger.d("UploadEngine", opId = op2) { "File enqueued: path=/sdcard/DCIM/Camera/IMG_TEST_FAIL.jpg name=IMG_TEST_FAIL.jpg size=8388608bytes" }
        LumenLogger.d("UploadEngine", opId = op2) { "Worker #1 picked item file='IMG_TEST_FAIL.jpg' size=8388608B queueRemaining=0" }
        LumenLogger.d("UploadEngine", opId = op2) { "Hashing complete algorithm=SHA-1 bytes=8388608 durationMs=68 sha1=b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6q7r8s9t0u1" }
        LumenLogger.d("UploadEngine", opId = op2) { "Local cache MISS" }
        LumenLogger.d("UploadEngine", opId = op2) { "Remote dedup MISS checkDurationMs=115" }
        LumenLogger.d("UploadEngine", opId = op2) { "Requesting upload token attempt=1/3 size=8388608B" }
        LumenLogger.d("UploadEngine", opId = op2) { "Upload token acquired successfully" }
        LumenLogger.w("Network", opId = op2) { "[POST 503 ERROR] https://photos.googleapis.com/data/upload/uploadmedia/interactive reqSize=8388608B respSize=45B duration=1500ms errBody='{\"error\":{\"code\":503,\"message\":\"Service Unavailable\"}}'" }
        LumenLogger.w("UploadEngine", opId = op2) { "Upload attempt 1/3 failed: HTTP 503 Service Unavailable. Retrying in 2000ms..." }
        LumenLogger.w("UploadEngine", opId = op2) { "Upload attempt 2/3 failed: java.net.SocketTimeoutException: timeout. Retrying in 4000ms..." }
        LumenLogger.e("UploadEngine", opId = op2) { "Upload FAILED after 3 attempts totalDurationMs=7800 reason=HTTP 503 Service Unavailable" }

        LumenLogger.w("Network", opId = "net_test003") {
            "[POST 500 ERROR] https://photos.googleapis.com/v1/mediaItems reqSize=512B respSize=88B duration=450ms errBody='{\"error\":{\"code\":500,\"message\":\"Internal server error\"}}'"
        }

        LumenLogger.d("Watcher") { "Raw observer event: path=/sdcard/DCIM/Camera/IMG_20261022_120400.jpg event=CREATE (0x100)" }
        LumenLogger.d("Watcher") { "Debounce complete (1500ms): 1 candidate paths" }
        LumenLogger.i("Watcher") { "Watcher enqueued 1 new media files: [IMG_20261022_120400.jpg]" }

        LumenLogger.d("Interaction") { "Click on 'Start Backup' at (x=540, y=1120)" }
        LumenLogger.animStart("screenTransition", "BackupScreen", "alpha", 0f, 1f, "spring(stiffness=400, damping=0.85)", "user_tap")
        LumenLogger.animEnd("screenTransition", "BackupScreen", 280L, 1f, true)

        LumenLogger.i("Settings") { "autoBackupEnabled changed: old=true -> new=false" }

        try {
            error("Simulated self-test diagnostic exception for crash logger verification")
        } catch (e: IllegalStateException) {
            LumenLogger.e("Crash", opId = "CRASH_TEST", tr = e) {
                "SIMULATED UNCAUGHT EXCEPTION: ${e.message}"
            }
        }

        LumenLogger.i("Diagnostics") { "=== LOGGING SELF-TEST COMPLETE: All events emitted successfully ===" }
    }
}
