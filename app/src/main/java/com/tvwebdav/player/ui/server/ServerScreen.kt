package com.tvwebdav.player.ui.server

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.theme.NetflixColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ServerScreen(
    viewModel: ServerViewModel,
    onServerConnected: (WebDavServer) -> Unit
) {
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val showEditor by viewModel.showEditor.collectAsStateWithLifecycle()
    val formState by viewModel.formState.collectAsStateWithLifecycle()
    val lanInputState by viewModel.lanInputState.collectAsStateWithLifecycle()
    val addBtnFocusRequester = remember { FocusRequester() }

    BackHandler(enabled = showEditor) {
        viewModel.closeEditor()
    }

    // Automatically connect when the user submits "Save & Connect" from their phone browser
    LaunchedEffect(viewModel) {
        viewModel.autoConnectedServer.collectLatest { saved ->
            onServerConnected(saved)
        }
    }

    LaunchedEffect(servers.isEmpty(), showEditor) {
        if (!showEditor && servers.isEmpty()) {
            runCatching { addBtnFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1C1010), NetflixColors.Background, NetflixColors.Background)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 20.dp)
        ) {
            // Compact Netflix-inspired header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "WEBFLIX",
                    color = NetflixColors.Red,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "TV",
                    color = NetflixColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "选择或添加 WebDAV 媒体库",
                    color = NetflixColors.TextMuted,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "我的 WebDAV 服务器",
                color = NetflixColors.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Generous 4-side contentPadding prevents focused 1.05x cards & borders from clipping
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 18.dp,
                    bottom = 36.dp
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                items(servers, key = { it.id }) { server ->
                    ServerCardItem(
                        server = server,
                        onConnect = { viewModel.selectServer(server, onServerConnected) },
                        onEdit = { viewModel.openEditServer(server) },
                        onDelete = { viewModel.deleteServer(server) }
                    )
                }

                item(key = "add_new_server") {
                    AddServerCard(
                        modifier = Modifier.focusRequester(addBtnFocusRequester),
                        onClick = viewModel::openAddServer
                    )
                }
            }
        }

        // Native centered modal Dialog traps D-pad focus inside the editor and handles TV BACK cleanly
        if (showEditor) {
            Dialog(
                onDismissRequest = viewModel::closeEditor,
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp, vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ServerEditorPanel(
                        state = formState,
                        lanState = lanInputState,
                        onNameChange = viewModel::updateName,
                        onBaseUrlChange = viewModel::updateBaseUrl,
                        onUsernameChange = viewModel::updateUsername,
                        onPasswordChange = viewModel::updatePassword,
                        onTrustSelfSignedChange = viewModel::updateTrustSelfSigned,
                        onTest = viewModel::testConnection,
                        onSave = { viewModel.saveServer(onServerConnected) },
                        onCancel = viewModel::closeEditor,
                        onRetryLan = viewModel::restartLanInputServer
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ServerCardItem(
    server: WebDavServer,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            onClick = onConnect,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            scale = CardDefaults.scale(focusedScale = 1.05f),
            border = CardDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(2.5.dp, NetflixColors.White),
                    shape = RoundedCornerShape(10.dp)
                )
            ),
            colors = CardDefaults.colors(
                containerColor = NetflixColors.Surface,
                focusedContainerColor = NetflixColors.SurfaceElevated
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF281819), NetflixColors.Surface)
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Cloud,
                            contentDescription = null,
                            tint = NetflixColors.Red,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = server.name,
                            color = NetflixColors.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Column {
                        Text(
                            text = server.baseUrl,
                            color = NetflixColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (server.username.isNotBlank()) "账号: ${server.username}" else "匿名访问",
                            color = NetflixColors.TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "编辑服务器",
                    tint = NetflixColors.TextSecondary
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "删除服务器",
                    tint = NetflixColors.Red
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddServerCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(1.5.dp, NetflixColors.BorderSubtle),
                shape = RoundedCornerShape(10.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.5.dp, NetflixColors.Red),
                shape = RoundedCornerShape(10.dp)
            )
        ),
        colors = CardDefaults.colors(
            containerColor = Color(0xFF1A1A1A),
            focusedContainerColor = NetflixColors.SurfaceElevated
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "添加 WebDAV 服务器",
                tint = NetflixColors.White,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "添加 WebDAV 服务器",
                color = NetflixColors.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ServerEditorPanel(
    state: ServerFormState,
    lanState: LanInputUiState,
    onNameChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTrustSelfSignedChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onRetryLan: () -> Unit
) {
    val dialogShape = RoundedCornerShape(16.dp)
    val saveButtonFocusRequester = remember { FocusRequester() }

    // Focus the primary action button on open so TV D-pad focus enters the Dialog cleanly
    // without auto-popping the on-screen keyboard over the QR code.
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { saveButtonFocusRequester.requestFocus() }
    }

    // Scroll modifier placed BEFORE inner padding so top header and bottom focused
    // buttons always retain full vertical breathing room without viewport clipping.
    Box(
        modifier = Modifier
            .widthIn(max = 880.dp)
            .fillMaxWidth(0.92f)
            .clip(dialogShape)
            .background(NetflixColors.Surface)
            .border(1.5.dp, NetflixColors.BorderSubtle, dialogShape)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 30.dp, vertical = 26.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Left column: TV remote / synced form fields
            Column(
                modifier = Modifier.weight(1.65f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (state.editingId == 0L) "添加 WebDAV 服务器" else "编辑 WebDAV 服务器",
                    color = NetflixColors.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                )

                TvTextInputField(
                    label = "名称",
                    value = state.name,
                    onValueChange = onNameChange,
                    placeholder = "如：家庭 NAS / Alist",
                    imeAction = ImeAction.Next,
                    modifier = Modifier.fillMaxWidth()
                )

                TvTextInputField(
                    label = "WebDAV 地址",
                    value = state.baseUrl,
                    onValueChange = onBaseUrlChange,
                    placeholder = "如：http://192.168.1.10:5244/dav",
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                    TvTextInputField(
                        label = "用户名（可选）",
                        value = state.username,
                        onValueChange = onUsernameChange,
                        placeholder = "留空则匿名访问",
                        imeAction = ImeAction.Next,
                        modifier = Modifier.weight(1f)
                    )
                    TvTextInputField(
                        label = "密码（可选）",
                        value = state.password,
                        onValueChange = onPasswordChange,
                        placeholder = "请输入密码",
                        isPassword = true,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Whole row is D-pad focusable and toggleable with TV remote OK key
                Surface(
                    onClick = { onTrustSelfSignedChange(!state.trustSelfSignedCert) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xFF181818),
                        focusedContainerColor = NetflixColors.SurfaceElevated
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            border = BorderStroke(1.5.dp, Color(0xFF2E2E2E)),
                            shape = RoundedCornerShape(8.dp)
                        ),
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, NetflixColors.Red),
                            shape = RoundedCornerShape(8.dp)
                        )
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "允许内网自签名 HTTPS 证书",
                            color = NetflixColors.TextPrimary,
                            fontSize = 14.sp
                        )
                        Switch(
                            checked = state.trustSelfSignedCert,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = NetflixColors.White,
                                checkedTrackColor = NetflixColors.Red,
                                uncheckedThumbColor = NetflixColors.TextSecondary,
                                uncheckedTrackColor = Color(0xFF333333)
                            )
                        )
                    }
                }

                state.testMessage?.let { msg ->
                    val msgColor = when (state.testSuccess) {
                        true -> NetflixColors.SuccessGreen
                        false -> NetflixColors.Red
                        null -> NetflixColors.TextSecondary
                    }
                    Text(text = msg, color = msgColor, fontSize = 13.sp)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 8.dp)
                ) {
                    Button(
                        onClick = onSave,
                        modifier = Modifier.focusRequester(saveButtonFocusRequester),
                        colors = ButtonDefaults.colors(
                            containerColor = NetflixColors.Red,
                            contentColor = NetflixColors.White,
                            focusedContainerColor = NetflixColors.White,
                            focusedContentColor = NetflixColors.Background
                        )
                    ) {
                        Text("保存并进入", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onTest,
                        enabled = !state.isTesting
                    ) {
                        Text(if (state.isTesting) "测试中..." else "测试连接")
                    }

                    OutlinedButton(onClick = onCancel) {
                        Text("取消")
                    }
                }
            }

            // Right column: LAN QR-code mobile input helper
            LanQrInputPanel(
                lanState = lanState,
                onRetry = onRetryLan,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LanQrInputPanel(
    lanState: LanInputUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF171717))
            .border(1.dp, Color(0xFF2C2C2C), RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 20.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.QrCode2,
                contentDescription = null,
                tint = NetflixColors.Red,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "手机扫码输入",
                color = NetflixColors.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        val qrUrl = lanState.qrUrl
        if (qrUrl != null) {
            QrCodeView(
                content = qrUrl,
                size = 168.dp
            )

            // Live connection indicator pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (lanState.isPhoneConnected) Color(0x2646D369) else Color(0xFF232323)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (lanState.isPhoneConnected) NetflixColors.SuccessGreen else NetflixColors.Red
                        )
                )
                Text(
                    text = lanState.statusText,
                    color = if (lanState.isPhoneConnected) NetflixColors.SuccessGreen else NetflixColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            lanState.displayAddress?.let { addr ->
                Text(
                    text = addr,
                    color = NetflixColors.TextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }

            Text(
                text = "微信或相机扫码，输入后实时同步到电视\n请确保手机与电视连接同一局域网",
                color = NetflixColors.TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = lanState.errorMessage ?: "正在启动局域网扫码服务...",
                color = NetflixColors.TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 24.dp)
            )
            if (lanState.errorMessage != null) {
                OutlinedButton(onClick = onRetry) {
                    Text("重试启动")
                }
            }
        }
    }
}

/**
 * Flicker-free Android TV text input using BasicTextField with a static external label
 * and solid 2dp rounded border — avoids Material3 OutlinedTextField's floating-label
 * BlendMode.Clear cutout that causes sibling border flickering on TV GPUs.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvTextInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next
) {
    var isFocused by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(8.dp)
    val borderColor = if (isFocused) NetflixColors.Red else Color(0xFF3E3E3E)
    val bgColor = if (isFocused) Color(0xFF262626) else Color(0xFF171717)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            color = if (isFocused) NetflixColors.White else NetflixColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal
        )

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = NetflixColors.White,
                fontSize = 15.sp
            ),
            cursorBrush = SolidColor(NetflixColors.Red),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused },
            decorationBox = { innerTextField ->
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(fieldShape)
                        .background(bgColor)
                        .border(2.dp, borderColor, fieldShape)
                        .padding(horizontal = 14.dp)
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = NetflixColors.TextMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
}
