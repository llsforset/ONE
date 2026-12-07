package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lensen.one.ui.FontScale

/** 「我」页点进去的小页面共用的几个小块：页面的骨架、分组标题、说明文字、一行设置、字体大小的加减档 */

/** 小页面的骨架：标题栏（关闭）+ 可以滚动的内容 */
@Composable
fun SettingPage(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            FormHeader(title, onClose)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = content)
        }
    }
}

/** 分组标题 */
@Composable
fun SettingsSection(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

/** 一句说明 */
@Composable
fun SettingHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** 一行设置：左边是标题（可以带一句说明），右边是按钮或开关 */
@Composable
fun SettingLine(
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text != null) SettingHint(text)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

/** 字体大小的加减档：两边是按钮，中间是档位名（档位见 FontScale） */
@Composable
fun FontScaleStepper(index: Int, label: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedIconButton(onClick = { onChange(index - 1) }, enabled = index > 0) {
            Icon(Icons.Outlined.Remove, contentDescription = "调小")
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        OutlinedIconButton(onClick = { onChange(index + 1) }, enabled = index < FontScale.STEPS.lastIndex) {
            Icon(Icons.Outlined.Add, contentDescription = "调大")
        }
    }
}
