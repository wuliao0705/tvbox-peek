package io.legado.app.api

import androidx.core.content.FileProvider

/** 阅读侧独立 FileProvider，避免与 app 更新 provider 同类合并冲突。 */
class LegadoFileProvider : FileProvider()
