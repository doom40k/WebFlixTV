package com.tvwebdav.player.ui.server

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.theme.NetflixColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ServerScreen(
    viewModel: ServerViewModel,
    onServerConnected: (WebDavServer) -> Unit
) {
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val showEditor by viewModel.showEditor.collectAsStateWithLifecycle()
    val formState by viewModel.formState.collectAsStateWithLifecycle()
    val addBtnFocusRequester = remember { FocusRequester() }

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
            .padding(horizontal = 48.dp, vertical = 36.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Netflix-inspired header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "WEBFLIX",
                    color = NetflixColors.Red,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "TV",
                    color = NetflixColors.TextSecondary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "选择或添加 WebDAV 媒体库",
                    color = NetflixColors.TextSecondary,
                    fontSize = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            if (showEditor) {
                ServerEditorPanel(
                    state = formState,
                    onNameChange = viewModel::updateName,
                    onBaseUrlChange = viewModel::updateBaseUrl,
                    onUsernameChange = viewModel::updateUsername,
                    onPasswordChange = viewModel::updatePassword,
                    onTrustSelfSignedChange = viewModel::updateTrustSelfSigned,
                    onTest = viewModel::testConnection,
                    onSave = { viewModel.saveServer(onServerConnected) },
                    onCancel = viewModel::closeEditor
                )
            } else {
                Text(
                    text = "我的 WebDAV 服务器",
                    color = NetflixColors.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(20.dp))

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    contentPadding = PaddingValues(bottom = 32.dp),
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
    onNameChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTrustSelfSignedChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = NetflixColors.Red,
        unfocusedBorderColor = NetflixColors.BorderSubtle,
        focusedTextColor = NetflixColors.White,
        unfocusedTextColor = NetflixColors.White,
        focusedLabelColor = NetflixColors.White,
        unfocusedLabelColor = NetflixColors.TextSecondary,
        cursorColor = NetflixColors.Red
    )

    Column(
        modifier = Modifier
            .fillMaxWidth(0.75f)
            .background(NetflixColors.Surface, RoundedCornerShape(14.dp))
            .padding(28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = if (state.editingId == 0L) "添加 WebDAV 服务器" else "编辑 WebDAV 服务器",
            color = NetflixColors.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        OutlinedTextField(
            value = state.name,
            onValueChange = onNameChange,
            label = { Text("名称（如：家庭 NAS / Alist）") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = state.baseUrl,
            onValueChange = onBaseUrlChange,
            label = { Text("WebDAV 地址（如：http://192.168.1.10:5244/dav）") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = { Text("用户名（可选）") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = state.password,
                onValueChange = onPasswordChange,
                label = { Text("密码（可选）") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = fieldColors,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "允许内网自签名 HTTPS 证书",
                color = NetflixColors.TextSecondary,
                fontSize = 15.sp
            )
            Switch(
                checked = state.trustSelfSignedCert,
                onCheckedChange = onTrustSelfSignedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = NetflixColors.White, checkedTrackColor = NetflixColors.Red)
            )
        }

        state.testMessage?.let { msg ->
            val msgColor = when (state.testSuccess) {
                true -> NetflixColors.SuccessGreen
                false -> NetflixColors.Red
                null -> NetflixColors.TextSecondary
            }
            Text(text = msg, color = msgColor, fontSize = 14.sp)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(
                onClick = onSave,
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
}
