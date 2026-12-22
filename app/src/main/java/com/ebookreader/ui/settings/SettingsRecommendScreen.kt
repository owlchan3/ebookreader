package com.ebookreader.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.data.network.PreferredGenre
import com.ebookreader.ui.common.AppBottomSheet
import com.ebookreader.ui.common.AppConfirmDialog
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsRecommendScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val recommendEnabled by viewModel.recommendEnabled.collectAsState()
    val preferredGenres by viewModel.preferredGenres.collectAsState()
    val googleBooksApiKey by viewModel.googleBooksApiKey.collectAsState()
    val customSearchUrls by viewModel.customSearchUrls.collectAsState()
    val customUrlStatus by viewModel.customUrlStatus.collectAsState()
    val pixivRefreshToken by viewModel.pixivRefreshToken.collectAsState()
    val pixivClientId by viewModel.pixivClientId.collectAsState()
    val pixivClientSecret by viewModel.pixivClientSecret.collectAsState()
    val pixivLoginStatus by viewModel.pixivLoginStatus.collectAsState()

    var editingGenre by remember { mutableStateOf<PreferredGenre?>(null) }
    var showAddGenreSheet by remember { mutableStateOf(false) }
    var showGoogleKeySheet by remember { mutableStateOf(false) }
    var showCustomUrlsSheet by remember { mutableStateOf(false) }
    var showPixivSheet by remember { mutableStateOf(false) }
    var showClearDismissedConfirm by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "智能推荐",
                archiveCode = "Curation",
                showBottomRule = true,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EBookTheme.spacing.lg, vertical = EBookTheme.spacing.md),
        ) {
            SettingsGroupCard {
                SettingsSwitchRow(
                    icon = ArcaneIcons.AstrolabeCompass,
                    title = "启用智能推荐",
                    subtitle = "开启后显示底部「推荐」页签与详情页相关推荐",
                    checked = recommendEnabled,
                    onCheckedChange = { viewModel.setRecommendEnabled(it) },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "偏好题材", indexCode = "01")
            SettingsGroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "点选题材可调整权重或补充英文对照标签；负权重表示排除。",
                        style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                        color = EBookTheme.colors.textSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    if (preferredGenres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            preferredGenres.forEach { g ->
                                InputChip(
                                    selected = false,
                                    onClick = { editingGenre = g },
                                    label = { Text("${g.name} · ${g.weight}", fontSize = 12.sp) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { viewModel.removePreferredGenre(g.name) },
                                            modifier = Modifier.size(16.dp),
                                        ) {
                                            Icon(
                                                ArcaneIcons.CloseCross,
                                                contentDescription = "删除",
                                                modifier = Modifier.size(12.dp),
                                                tint = EBookTheme.colors.textSecondary,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    TextButton(onClick = { showAddGenreSheet = true }) {
                        Icon(ArcaneIcons.CrossPlus, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加偏好题材", fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "外部书源与凭证", indexCode = "02")
            SettingsGroupCard {
                SettingsValueRow(
                    label = "Google Books 密钥",
                    value = if (googleBooksApiKey.isNotBlank()) "已配置" else "可选",
                    onClick = { showGoogleKeySheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "自定义补充搜索地址",
                    value = if (customSearchUrls.isEmpty()) "未配置" else "${customSearchUrls.size} 个地址",
                    onClick = { showCustomUrlsSheet = true },
                )
                SettingsHairlineDivider(insetStart = false)
                SettingsValueRow(
                    label = "Pixiv 小说",
                    value = if (pixivRefreshToken.isNotBlank()) "已配置" else "可选",
                    onClick = { showPixivSheet = true },
                )
            }

            Spacer(Modifier.height(EBookTheme.spacing.xl))
            SettingsGroupHeader(title = "维护", indexCode = "03")
            SettingsGroupCard {
                SettingsValueRow(
                    label = "清空不感兴趣记录",
                    value = "点击清空",
                    isDanger = true,
                    onClick = { showClearDismissedConfirm = true },
                )
            }
            Spacer(Modifier.height(EBookTheme.spacing.xl))
        }
    }

    if (showAddGenreSheet) {
        var newGenre by remember { mutableStateOf("") }
        AppBottomSheet(title = "添加偏好题材", archiveCode = "GENRE", onDismissRequest = { showAddGenreSheet = false }) {
            Text(
                "输入你喜欢的题材关键词（如「克苏鲁」「无限流」「硬科幻」）。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = newGenre,
                onValueChange = { newGenre = it },
                label = { Text("题材名称") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showAddGenreSheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = newGenre.isNotBlank(),
                    onClick = {
                        viewModel.addPreferredGenre(newGenre.trim())
                        showAddGenreSheet = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("添加") }
            }
        }
    }

    editingGenre?.let { g ->
        var weightInput by remember(g.name) { mutableStateOf(g.weight.toString()) }
        var englishInput by remember(g.name) { mutableStateOf(g.englishTags) }
        AppBottomSheet(title = "编辑题材：${g.name}", archiveCode = "WEIGHT", onDismissRequest = { editingGenre = null }) {
            Text(
                "权重越高推荐越优先（默认 1，负数表示排除）。英文标签用 | 或逗号分隔，留空使用内置对照。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = weightInput,
                onValueChange = { weightInput = it },
                label = { Text("权重") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = englishInput,
                onValueChange = { englishInput = it },
                label = { Text("英文标签（可选）") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { editingGenre = null }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        weightInput.toDoubleOrNull()?.let { viewModel.setPreferredGenreWeight(g.name, it) }
                        viewModel.setPreferredGenreEnglishTags(g.name, englishInput.trim())
                        editingGenre = null
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }

    if (showGoogleKeySheet) {
        var keyInput by remember(googleBooksApiKey) { mutableStateOf(googleBooksApiKey) }
        AppBottomSheet(title = "Google Books 密钥", archiveCode = "KEY", onDismissRequest = { showGoogleKeySheet = false }) {
            Text(
                "可选。留空使用匿名额度（易触顶），填写自己的 Books API Key 可获得更高配额。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("API Key") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showGoogleKeySheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.setGoogleBooksApiKey(keyInput.trim())
                        showGoogleKeySheet = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }

    if (showCustomUrlsSheet) {
        var newUrl by remember { mutableStateOf("") }
        AppBottomSheet(title = "自定义补充搜索地址", archiveCode = "SOURCES", onDismissRequest = { showCustomUrlsSheet = false }) {
            Text(
                "可添加多个网文搜索地址，推荐搜索时逐个尝试。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            if (customSearchUrls.isNotEmpty()) {
                customSearchUrls.forEach { url ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(url, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1)
                        when (customUrlStatus[url]) {
                            true -> Text("生效", fontSize = 12.sp, color = EBookTheme.colors.success)
                            false -> Text("失效", fontSize = 12.sp, color = EBookTheme.colors.danger)
                            else -> Unit
                        }
                        IconButton(onClick = { viewModel.removeCustomSearchUrl(url) }, modifier = Modifier.size(28.dp)) {
                            Icon(ArcaneIcons.TrashCanister, "删除", Modifier.size(16.dp), tint = EBookTheme.colors.danger)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = EBookTheme.colors.divider)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it },
                    label = { Text("新地址") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = newUrl.isNotBlank(),
                    onClick = {
                        viewModel.addCustomSearchUrl(newUrl.trim())
                        newUrl = ""
                    },
                ) { Text("添加") }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { viewModel.testCustomSearchUrls() }) { Text("测试地址是否生效") }
        }
    }

    if (showPixivSheet) {
        var tokenInput by remember(pixivRefreshToken) { mutableStateOf(pixivRefreshToken) }
        var clientIdInput by remember(pixivClientId) { mutableStateOf(pixivClientId) }
        var clientSecretInput by remember(pixivClientSecret) { mutableStateOf(pixivClientSecret) }
        AppBottomSheet(title = "Pixiv 小说", archiveCode = "PIXIV", onDismissRequest = { showPixivSheet = false }) {
            Text(
                "只需填写 refresh_token，client_id / client_secret 已默认填入公开值，一般无需修改。",
                style = EBookTheme.typography.bodySecondary,
                color = EBookTheme.colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(tokenInput, { tokenInput = it }, label = { Text("refresh_token") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(clientIdInput, { clientIdInput = it }, label = { Text("client_id") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(clientSecretInput, { clientSecretInput = it }, label = { Text("client_secret") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    viewModel.setPixivRefreshToken(tokenInput.trim())
                    viewModel.setPixivClientId(clientIdInput.trim())
                    viewModel.setPixivClientSecret(clientSecretInput.trim())
                    viewModel.testPixivLogin()
                }) { Text("测试登录") }
                Spacer(Modifier.width(8.dp))
                Text(
                    pixivLoginStatus.orEmpty(),
                    fontSize = 12.sp,
                    color = when (pixivLoginStatus) {
                        "连接成功" -> EBookTheme.colors.success
                        "测试中…" -> EBookTheme.colors.textSecondary
                        else -> EBookTheme.colors.danger
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showPixivSheet = false }) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.setPixivRefreshToken(tokenInput.trim())
                        viewModel.setPixivClientId(clientIdInput.trim())
                        viewModel.setPixivClientSecret(clientSecretInput.trim())
                        showPixivSheet = false
                    },
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EBookTheme.colors.accent,
                        contentColor = EBookTheme.colors.onAccent,
                    ),
                ) { Text("保存") }
            }
        }
    }

    if (showClearDismissedConfirm) {
        AppConfirmDialog(
            title = "清空不感兴趣记录",
            archiveCode = "RESET",
            message = "清空后，此前标记为「不感兴趣」的书籍可能会重新出现在推荐列表中。",
            confirmText = "清空",
            isDanger = true,
            onConfirm = {
                viewModel.clearDismissedRecommendations()
                showClearDismissedConfirm = false
                Toast.makeText(context, "已清空不感兴趣记录", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showClearDismissedConfirm = false },
        )
    }
}
