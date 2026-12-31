package com.quran.mobile.feature.audiobar

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import com.quran.labs.androidquran.common.ui.core.LocalQuranColors
import com.quran.labs.androidquran.common.ui.core.QuranIcons
import com.quran.labs.androidquran.common.ui.core.QuranTheme

/**
 * Idle reader bar with no connection to the regular audio presenter or its reciter.
 * Keep the original card shape and navigation bar padding.
 */
class QiraatAudioBar(
  context: Context,
  private val edition: String,
  private val unavailable: String,
  private val showReciters: () -> Unit
) : AbstractComposeView(context) {
  @Composable
  override fun Content() {
    QuranTheme {
      val shape = CardDefaults.shape
      val top = if (shape is RoundedCornerShape) {
        shape.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
      } else shape
      Card(shape = top, modifier = Modifier.fillMaxWidth()) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth()
            .padding(
              WindowInsets.navigationBars.add(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal.plus(WindowInsetsSides.Bottom)).asPaddingValues()
            )
            .padding(top = 8.dp).padding(horizontal = 16.dp)
            .heightIn(min = dimensionResource(R.dimen.audiobar_height))
        ) {
          IconButton(enabled = false, onClick = {}) {
            Icon(QuranIcons.PlayArrow, contentDescription = unavailable)
          }
          TextButton(modifier = Modifier.weight(1f), onClick = showReciters) {
            val color = LocalQuranColors.current.defaultTextColor
            Text(edition, color = color)
            Spacer(modifier = Modifier.weight(1f))
            Icon(QuranIcons.ExpandMore, contentDescription = null, tint = color)
          }
        }
      }
    }
  }
}
