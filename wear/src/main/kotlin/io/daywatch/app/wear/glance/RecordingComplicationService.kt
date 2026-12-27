package io.daywatch.app.wear.glance

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import io.daywatch.app.wear.R
import io.daywatch.app.wear.WearMainActivity
import io.daywatch.app.wear.service.WatchRecordingService

/**
 * Watch face shortcut that shows whether Daywatch is recording and opens the app.
 * A tap does not start recording, because a watch face is easy to touch by accident.
 */
class RecordingComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, RecordingGlance.OFF, null)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, WearMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return build(request.complicationType, RecordingGlance.of(WatchRecordingService.status.value.state), openApp)
    }

    private fun build(type: ComplicationType, glance: RecordingGlance, tapAction: PendingIntent?): ComplicationData? {
        val description = PlainComplicationText.Builder(glance.longText).build()
        val icon = MonochromaticImage.Builder(
            Icon.createWithResource(this, R.drawable.ic_daywatch_notification)
        ).build()
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(glance.shortText).build(),
                contentDescription = description
            ).setMonochromaticImage(icon).setTapAction(tapAction).build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = description,
                contentDescription = description
            ).setMonochromaticImage(icon).setTapAction(tapAction).build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = icon,
                contentDescription = description
            ).setTapAction(tapAction).build()

            else -> null
        }
    }
}
