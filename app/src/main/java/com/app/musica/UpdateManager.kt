    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) updateInfo = null },
            title = { Text("Atualização disponível (${info.tagName})") },
            text = {
                if (isDownloadingUpdate) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (updateProgress >= 100) "Abrindo instalador..." else "Baixando nova versão...",
                                color = Color.White,
                                fontSize = 14.sp
                            )
                            if (updateProgress >= 0) {
                                Text(
                                    text = "$updateProgress%",
                                    color = AccentCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        if (updateProgress >= 0) {
                            LinearProgressIndicator(
                                progress = { updateProgress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentCyan,
                                trackColor = Color(0x33FFFFFF)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentCyan,
                                trackColor = Color(0x33FFFFFF)
                            )
                        }
                    }
                } else {
                    Text("Uma nova versão do SSD Music está pronta para instalar.")
                }
            },
            confirmButton = {
                if (!isDownloadingUpdate) {
                    Button(onClick = {
                        scope.launch {
                            isDownloadingUpdate = true
                            updateProgress = 0
                            val ok = UpdateManager.downloadAndInstall(
                                context = context,
                                apkUrl = info.apkUrl,
                                onProgress = { pct -> updateProgress = pct }
                            )
                            isDownloadingUpdate = false
                            if (ok) updateInfo = null
                        }
                    }) { Text("Atualizar agora") }
                }
            },
            dismissButton = {
                if (!isDownloadingUpdate) {
                    TextButton(onClick = { updateInfo = null }) { Text("Depois") }
                }
            }
        )
    }
