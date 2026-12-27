package io.daywatch.app.wear.tile

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.daywatch.app.wear.WearMainActivity
import io.daywatch.app.wear.glance.RecordingGlance
import io.daywatch.app.wear.service.WatchRecordingService

/**
 * Galaxy Watch Tile for one-tap launch and recording status glance.
 */
class DaywatchTileService : TileService() {

    companion object {
        private const val RESOURCES_VERSION = "1"
    }

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val glance = RecordingGlance.of(WatchRecordingService.status.value.state)
        val isActive = glance != RecordingGlance.OFF

        val openAppClickable = ModifiersBuilders.Clickable.Builder()
            .setId("open_daywatch")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(WearMainActivity::class.java.name)
                            .build()
                    )
                    .build()
            )
            .build()

        val label = when (glance) {
            RecordingGlance.OFF -> "하루의 대화를\n글로 남기세요"
            RecordingGlance.ON -> "녹음 진행 중"
            RecordingGlance.PAUSED -> "녹음 일시 정지"
        }
        val buttonText = if (isActive) "열기" else "시작"

        // The bottom of a tile only has room for a compact chip; a round button gets cut off
        val primaryButton = CompactChip.Builder(this, buttonText, openAppClickable, requestParams.deviceConfiguration)
            .setChipColors(
                ChipColors(
                    /* backgroundColor = */ argb(0xFFF65863.toInt()),
                    /* contentColor = */ argb(0xFFF7F3EE.toInt())
                )
            )
            .build()

        val layout = PrimaryLayout.Builder(requestParams.deviceConfiguration)
            .setPrimaryLabelTextContent(
                Text.Builder(this, "하루지기")
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                    .setColor(argb(0xFFF3B796.toInt()))
                    .build()
            )
            .setContent(
                LayoutElementBuilders.Box.Builder()
                    .setWidth(expand())
                    .setHeight(dp(56f))
                    .addContent(
                        Text.Builder(this, label)
                            .setTypography(Typography.TYPOGRAPHY_BODY1)
                            .setMaxLines(2)
                            .setColor(argb(0xFFF7F3EE.toInt()))
                            .build()
                    )
                    .build()
            )
            .setPrimaryChipContent(primaryButton)
            .build()

        val timeline = TimelineBuilders.Timeline.Builder()
            .addTimelineEntry(
                TimelineBuilders.TimelineEntry.Builder()
                    .setLayout(
                        LayoutElementBuilders.Layout.Builder()
                            .setRoot(layout)
                            .build()
                    )
                    .build()
            )
            .build()

        return Futures.immediateFuture(
            TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(timeline)
                .build()
        )
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .build()
        )
    }
}
