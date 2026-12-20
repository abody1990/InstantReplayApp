package com.instantreplay.camera

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.transition.TransitionManager
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : AppCompatActivity() {

    enum class ViewMode { FULL_CAMERA, SPLIT_SCREEN, PIP }

    private lateinit var rootLayout: ConstraintLayout
    private lateinit var viewFinder: PreviewView
    private lateinit var replayPlayerView: PlayerView
    private lateinit var replaySpeedControls: View
    private lateinit var proSettingsPanel: View

    private lateinit var btnRecord: Button
    private lateinit var btnReplay: Button
    private lateinit var btnToggleLayout: Button
    private lateinit var btnCloseReplay: Button

    private lateinit var btnTorch: Button
    private lateinit var btnProSettings: Button
    private lateinit var btnResHD: Button
    private lateinit var btnResFHD: Button
    private lateinit var btnResUHD: Button
    private lateinit var btnManualMode: Button

    private lateinit var tvZoomLabel: TextView
    private lateinit var seekZoom: SeekBar
    private lateinit var tvEvLabel: TextView
    private lateinit var seekEv: SeekBar
    private lateinit var tvIsoLabel: TextView
    private lateinit var seekIso: SeekBar
    private lateinit var tvShutterLabel: TextView
    private lateinit var seekShutter: SeekBar

    private lateinit var btnRewind5s: Button
    private lateinit var btnSpeed025: Button
    private lateinit var btnSpeed05: Button
    private lateinit var btnSpeed1: Button
    private lateinit var btnSaveHighlight: Button

    private var currentMode = ViewMode.FULL_CAMERA

    private var camera: Camera? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var currentRecording: Recording? = null
    private var isLoopRecording = false

    // إعدادات البرو
    private var selectedQuality: Quality = Quality.HD
    private var isTorchOn = false
    private var isManualMode = false
    private var currentIso = 400
    private var currentShutterDenom = 120 // 1/120 ثانية

    private lateinit var ringBuffer: RingBufferManager
    private lateinit var videoMerger: VideoMerger
    private var exoPlayer: ExoPlayer? = null

    private val handler = Handler(Looper.getMainLooper())
    private val chunkDurationMs = 5000L

    private val requiredPermissions: Array<String>
        get() = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        ).apply {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val allGranted = permissions.entries.all { it.value }
            if (allGranted) {
                startCamera()
            } else {
                Toast.makeText(this, "يجب منح صلاحية الكاميرا والمايكروفون لتشغيل التطبيق", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootLayout = findViewById(R.id.rootLayout)
        viewFinder = findViewById(R.id.viewFinder)
        replayPlayerView = findViewById(R.id.replayPlayerView)
        replaySpeedControls = findViewById(R.id.replaySpeedControls)
        proSettingsPanel = findViewById(R.id.proSettingsPanel)

        btnRecord = findViewById(R.id.btnRecord)
        btnReplay = findViewById(R.id.btnReplay)
        btnToggleLayout = findViewById(R.id.btnToggleLayout)
        btnCloseReplay = findViewById(R.id.btnCloseReplay)

        btnTorch = findViewById(R.id.btnTorch)
        btnProSettings = findViewById(R.id.btnProSettings)
        btnResHD = findViewById(R.id.btnResHD)
        btnResFHD = findViewById(R.id.btnResFHD)
        btnResUHD = findViewById(R.id.btnResUHD)
        btnManualMode = findViewById(R.id.btnManualMode)

        tvZoomLabel = findViewById(R.id.tvZoomLabel)
        seekZoom = findViewById(R.id.seekZoom)
        tvEvLabel = findViewById(R.id.tvEvLabel)
        seekEv = findViewById(R.id.seekEv)
        tvIsoLabel = findViewById(R.id.tvIsoLabel)
        seekIso = findViewById(R.id.seekIso)
        tvShutterLabel = findViewById(R.id.tvShutterLabel)
        seekShutter = findViewById(R.id.seekShutter)

        btnRewind5s = findViewById(R.id.btnRewind5s)
        btnSpeed025 = findViewById(R.id.btnSpeed025)
        btnSpeed05 = findViewById(R.id.btnSpeed05)
        btnSpeed1 = findViewById(R.id.btnSpeed1)
        btnSaveHighlight = findViewById(R.id.btnSaveHighlight)

        ringBuffer = RingBufferManager(cacheDir, maxChunks = 6)
        videoMerger = VideoMerger(this)

        setupProControls()
        updateResolutionButtonsUI()

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(requiredPermissions)
        }

        btnRecord.setOnClickListener {
            if (isLoopRecording) stopLoopRecording() else startLoopRecording()
        }

        btnReplay.setOnClickListener {
            openInstantReplay()
        }

        btnToggleLayout.setOnClickListener {
            val nextMode = if (currentMode == ViewMode.SPLIT_SCREEN) ViewMode.PIP else ViewMode.SPLIT_SCREEN
            applyViewMode(nextMode)
        }

        btnCloseReplay.setOnClickListener {
            closeInstantReplay()
        }

        btnRewind5s.setOnClickListener { rewind5Seconds() }
        btnSpeed025.setOnClickListener { setReplaySpeed(0.25f) }
        btnSpeed05.setOnClickListener { setReplaySpeed(0.5f) }
        btnSpeed1.setOnClickListener { setReplaySpeed(1.0f) }
        btnSaveHighlight.setOnClickListener { saveHighlightClip() }
    }

    private fun setupProControls() {
        btnProSettings.setOnClickListener {
            proSettingsPanel.visibility =
                if (proSettingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        btnTorch.setOnClickListener {
            isTorchOn = !isTorchOn
            camera?.cameraControl?.enableTorch(isTorchOn)
            btnTorch.alpha = if (isTorchOn) 1.0f else 0.6f
        }

        btnResHD.setOnClickListener { changeResolution(Quality.HD) }
        btnResFHD.setOnClickListener { changeResolution(Quality.FHD) }
        btnResUHD.setOnClickListener { changeResolution(Quality.UHD) }

        seekZoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val linearZoom = progress / 100f
                camera?.cameraControl?.setLinearZoom(linearZoom)
                val zoomRatio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: (1f + linearZoom * 4f)
                tvZoomLabel.text = String.format("التقريب (Zoom): %.1fx", zoomRatio)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        seekEv.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val cam = camera ?: return
                val range = cam.cameraInfo.exposureState.exposureCompensationRange
                val index = range.lower + ((range.upper - range.lower) * progress / 100)
                cam.cameraControl.setExposureCompensationIndex(index)
                tvEvLabel.text = "التعريض (EV): $index"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnManualMode.setOnClickListener {
            isManualMode = !isManualMode
            seekIso.isEnabled = isManualMode
            seekShutter.isEnabled = isManualMode
            btnManualMode.text = if (isManualMode) {
                "التحكم اليدوي (ISO / الغالق): يدوي (PRO)"
            } else {
                "التحكم اليدوي (ISO / الغالق): تلقائي"
            }
            applyManualExposureSettings()
        }

        seekIso.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentIso = (100 + progress).coerceAtLeast(100)
                if (isManualMode) {
                    tvIsoLabel.text = "ISO: $currentIso"
                    applyManualExposureSettings()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        seekShutter.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                // من 1/30 ثانية حتى 1/1000 ثانية
                currentShutterDenom = 30 + (progress * 970 / 100)
                if (isManualMode) {
                    tvShutterLabel.text = "سرعة الغالق (Shutter): 1/${currentShutterDenom}s"
                    applyManualExposureSettings()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyManualExposureSettings() {
        val cam = camera ?: return
        val camera2Control = Camera2CameraControl.from(cam.cameraControl)

        if (isManualMode) {
            val exposureTimeNs = 1_000_000_000L / currentShutterDenom
            tvIsoLabel.text = "ISO: $currentIso"
            tvShutterLabel.text = "سرعة الغالق (Shutter): 1/${currentShutterDenom}s"

            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, currentIso)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureTimeNs)
                .build()
            camera2Control.setCaptureRequestOptions(options)
        } else {
            tvIsoLabel.text = "ISO: تلقائي"
            tvShutterLabel.text = "سرعة الغالق (Shutter): تلقائي"

            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                .build()
            camera2Control.setCaptureRequestOptions(options)
        }
    }

    private fun changeResolution(quality: Quality) {
        if (isLoopRecording) {
            Toast.makeText(this, "أوقف التصوير أولاً لتغيير الدقة", Toast.LENGTH_SHORT).show()
            return
        }
        selectedQuality = quality
        updateResolutionButtonsUI()
        startCamera()
        val label = when (quality) {
            Quality.UHD -> "4K (UHD)"
            Quality.FHD -> "1080p (FHD)"
            else -> "720p (HD)"
        }
        Toast.makeText(this, "تم ضبط الدقة على $label", Toast.LENGTH_SHORT).show()
    }

    private fun updateResolutionButtonsUI() {
        btnResHD.alpha = if (selectedQuality == Quality.HD) 1.0f else 0.5f
        btnResFHD.alpha = if (selectedQuality == Quality.FHD) 1.0f else 0.5f
        btnResUHD.alpha = if (selectedQuality == Quality.UHD) 1.0f else 0.5f
    }

    private fun allPermissionsGranted(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun applyViewMode(mode: ViewMode) {
        currentMode = mode
        TransitionManager.beginDelayedTransition(rootLayout)

        val set = ConstraintSet()
        set.clone(rootLayout)

        when (mode) {
            ViewMode.FULL_CAMERA -> {
                replayPlayerView.visibility = View.GONE
                replaySpeedControls.visibility = View.GONE
                btnToggleLayout.visibility = View.GONE
                btnCloseReplay.visibility = View.GONE

                set.clear(R.id.liveCameraContainer)
                set.constrainWidth(R.id.liveCameraContainer, ConstraintSet.MATCH_CONSTRAINT)
                set.constrainHeight(R.id.liveCameraContainer, ConstraintSet.MATCH_CONSTRAINT)
                set.connect(R.id.liveCameraContainer, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
                set.connect(R.id.liveCameraContainer, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
                set.connect(R.id.liveCameraContainer, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.connect(R.id.liveCameraContainer, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            }

            ViewMode.SPLIT_SCREEN -> {
                proSettingsPanel.visibility = View.GONE
                replayPlayerView.visibility = View.VISIBLE
                replaySpeedControls.visibility = View.VISIBLE
                btnToggleLayout.visibility = View.VISIBLE
                btnCloseReplay.visibility = View.VISIBLE
                btnToggleLayout.text = "وضع PiP"

                set.clear(R.id.liveCameraContainer)
                set.constrainWidth(R.id.liveCameraContainer, ConstraintSet.MATCH_CONSTRAINT)
                set.constrainHeight(R.id.liveCameraContainer, ConstraintSet.MATCH_CONSTRAINT)
                set.connect(R.id.liveCameraContainer, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
                set.connect(R.id.liveCameraContainer, ConstraintSet.BOTTOM, R.id.middleGuideline, ConstraintSet.TOP)
                set.connect(R.id.liveCameraContainer, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.connect(R.id.liveCameraContainer, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)

                set.clear(R.id.replayPlayerView)
                set.constrainWidth(R.id.replayPlayerView, ConstraintSet.MATCH_CONSTRAINT)
                set.constrainHeight(R.id.replayPlayerView, ConstraintSet.MATCH_CONSTRAINT)
                set.connect(R.id.replayPlayerView, ConstraintSet.TOP, R.id.middleGuideline, ConstraintSet.BOTTOM)
                set.connect(R.id.replayPlayerView, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
                set.connect(R.id.replayPlayerView, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.connect(R.id.replayPlayerView, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            }

            ViewMode.PIP -> {
                proSettingsPanel.visibility = View.GONE
                replayPlayerView.visibility = View.VISIBLE
                replaySpeedControls.visibility = View.VISIBLE
                btnToggleLayout.visibility = View.VISIBLE
                btnCloseReplay.visibility = View.VISIBLE
                btnToggleLayout.text = "شاشة مقسومة"

                set.clear(R.id.replayPlayerView)
                set.constrainWidth(R.id.replayPlayerView, ConstraintSet.MATCH_CONSTRAINT)
                set.constrainHeight(R.id.replayPlayerView, ConstraintSet.MATCH_CONSTRAINT)
                set.connect(R.id.replayPlayerView, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
                set.connect(R.id.replayPlayerView, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
                set.connect(R.id.replayPlayerView, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.connect(R.id.replayPlayerView, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)

                val pipWidthPx = (120 * resources.displayMetrics.density).toInt()
                val pipHeightPx = (180 * resources.displayMetrics.density).toInt()
                val marginPx = (16 * resources.displayMetrics.density).toInt()

                set.clear(R.id.liveCameraContainer)
                set.constrainWidth(R.id.liveCameraContainer, pipWidthPx)
                set.constrainHeight(R.id.liveCameraContainer, pipHeightPx)
                set.connect(R.id.liveCameraContainer, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP, marginPx)
                set.connect(R.id.liveCameraContainer, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END, marginPx)
            }
        }

        set.applyTo(rootLayout)
    }

    private fun openInstantReplay() {
        val chunks = ringBuffer.getReplayChunks()
        if (chunks.isEmpty()) {
            Toast.makeText(this, "انتظر 5 ثوانٍ لتسجيل أول مقطع...", Toast.LENGTH_SHORT).show()
            return
        }

        applyViewMode(ViewMode.SPLIT_SCREEN)

        if (exoPlayer == null) {
            exoPlayer = ExoPlayer.Builder(this).build()
            replayPlayerView.player = exoPlayer
        }

        val mediaItems = chunks.map { MediaItem.fromUri(Uri.fromFile(it)) }
        exoPlayer?.apply {
            setMediaItems(mediaItems)
            prepare()
            play()
        }
        setReplaySpeed(0.5f)
    }

    private fun closeInstantReplay() {
        exoPlayer?.pause()
        applyViewMode(ViewMode.FULL_CAMERA)
    }

    private fun setReplaySpeed(speed: Float) {
        exoPlayer?.playbackParameters = PlaybackParameters(speed)
        btnSpeed025.alpha = if (speed == 0.25f) 1.0f else 0.5f
        btnSpeed05.alpha = if (speed == 0.5f) 1.0f else 0.5f
        btnSpeed1.alpha = if (speed == 1.0f) 1.0f else 0.5f
    }

    private fun rewind5Seconds() {
        val player = exoPlayer ?: return
        val rewindMs = 5000L
        val currentPos = player.currentPosition

        if (currentPos >= rewindMs) {
            player.seekTo(currentPos - rewindMs)
        } else if (player.hasPreviousMediaItem()) {
            val remainingMs = rewindMs - currentPos
            val prevIndex = player.previousMediaItemIndex
            val targetPos = (chunkDurationMs - remainingMs).coerceAtLeast(0L)
            player.seekTo(prevIndex, targetPos)
        } else {
            player.seekTo(0L)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(viewFinder.surfaceProvider)
            }
            val qualitySelector = QualitySelector.from(
                selectedQuality,
                FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            videoCapture = VideoCapture.withOutput(recorder)
            cameraProvider.unbindAll()
            camera = cameraProvider.bindToLifecycle(
                this, CameraSelector.DEFAULT_BACK_CAMERA, preview, videoCapture
            )
            if (isTorchOn) camera?.cameraControl?.enableTorch(true)
            if (isManualMode) applyManualExposureSettings()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startLoopRecording() {
        isLoopRecording = true
        btnRecord.text = "إيقاف التصوير"
        recordNextChunk()
    }

    private fun stopLoopRecording() {
        isLoopRecording = false
        btnRecord.text = "بدء التصوير"
        handler.removeCallbacksAndMessages(null)
        currentRecording?.stop()
        currentRecording = null
        handler.postDelayed({ saveCurrentBufferToGallery() }, 500)
    }

    private fun recordNextChunk() {
        if (!isLoopRecording) return
        val capture = videoCapture ?: return
        val chunkFile = ringBuffer.createNextChunkFile()
        val outputOptions = FileOutputOptions.Builder(chunkFile).build()

        val pendingRecording = capture.output.prepareRecording(this, outputOptions)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pendingRecording.withAudioEnabled()
        }

        currentRecording = pendingRecording.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                if (!event.hasError()) ringBuffer.onChunkCompleted(chunkFile)
                if (isLoopRecording) recordNextChunk()
            }
        }

        handler.postDelayed({ currentRecording?.stop() }, chunkDurationMs)
    }

    private fun saveHighlightClip() {
        val snapshotFiles = ringBuffer.createHighlightSnapshot(count = 2)
        if (snapshotFiles.isEmpty()) {
            Toast.makeText(this, "لا توجد لقطة كافية للحفظ بعد", Toast.LENGTH_SHORT).show()
            return
        }

        btnSaveHighlight.isEnabled = false
        Toast.makeText(this, "جاري حفظ اللقطة في الاستوديو...", Toast.LENGTH_SHORT).show()

        videoMerger.mergeAndSaveToGallery(
            chunks = snapshotFiles,
            onSuccess = {
                snapshotFiles.forEach { if (it.exists()) it.delete() }
                btnSaveHighlight.isEnabled = true
                Toast.makeText(this, "تم حفظ اللقطة المميزة (Highlight) في الاستوديو!", Toast.LENGTH_SHORT).show()
            },
            onError = { errorMsg ->
                snapshotFiles.forEach { if (it.exists()) it.delete() }
                btnSaveHighlight.isEnabled = true
                Toast.makeText(this, "فشل حفظ اللقطة: $errorMsg", Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun saveCurrentBufferToGallery() {
        val chunks = ringBuffer.getReplayChunks()
        if (chunks.isEmpty()) return
        Toast.makeText(this, "جاري دمج وحفظ الفيديو في الاستوديو...", Toast.LENGTH_SHORT).show()
        videoMerger.mergeAndSaveToGallery(
            chunks = chunks,
            onSuccess = {
                Toast.makeText(this, "تم حفظ الفيديو بنجاح!", Toast.LENGTH_LONG).show()
                ringBuffer.clearAll()
            },
            onError = { errorMsg ->
                Toast.makeText(this, "فشل الحفظ: $errorMsg", Toast.LENGTH_LONG).show()
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        isLoopRecording = false
        handler.removeCallbacksAndMessages(null)
        currentRecording?.stop()
        exoPlayer?.release()
        ringBuffer.clearAll()
    }
}
