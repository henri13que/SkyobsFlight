package com.skyguard.flight.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.R
import com.skyguard.flight.ui.theme.TextFamily

@Composable
internal fun SkyGuardBrandMark(screenTitle: String? = null, subtitle: String? = null) {
    val appName = stringResource(R.string.app_name)
    val brandColor = colorResource(R.color.brand_name)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val iconStyle = com.skyguard.flight.ui.theme.LocalAppIconStyle.current
        Image(
            painter = painterResource(iconStyle.markDrawable),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
        )
        Column {
            if (screenTitle != null) {
                Text(appName, color = brandColor, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = TextFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(screenTitle, fontWeight = FontWeight.Bold, lineHeight = 26.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(appName, color = brandColor, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Black,
                    fontFamily = TextFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            subtitle?.takeIf(String::isNotBlank)?.let {
                Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = TextFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
