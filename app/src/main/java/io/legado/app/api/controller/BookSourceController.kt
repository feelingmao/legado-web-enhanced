package io.legado.app.api.controller


import android.text.TextUtils
import io.legado.app.api.ReturnData
import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.help.config.AppConfig
import io.legado.app.help.source.SourceHelp
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject

object BookSourceController {

    val sources: ReturnData
        get() {
            val bookSources = appDb.bookSourceDao.all
            val returnData = ReturnData()
            return if (bookSources.isEmpty()) {
                returnData.setErrorMsg("设备源列表为空")
            } else returnData.setData(bookSources)
        }

    /**
     * 搜索范围：scope 为空=全部书源，否则为逗号分隔的分组名/单源(名称::url)
     * 与 App 端「搜索范围」共用 AppConfig.searchScope
     */
    val searchScope: ReturnData
        get() {
            val returnData = ReturnData()
            val data = hashMapOf<String, Any>()
            data["scope"] = AppConfig.searchScope
            data["groups"] = appDb.bookSourceDao.allEnabledGroups()
            // 书源地址 -> 分组 的轻量映射（取自 book_sources_part 视图，不含规则正文），
            // 供网页端按分组过滤书架，避免拉全量书源
            val groupMap = HashMap<String, String>(64)
            appDb.bookSourceDao.allPart.forEach { part ->
                val group = part.bookSourceGroup
                if (!group.isNullOrBlank()) {
                    groupMap[part.bookSourceUrl] = group
                }
            }
            data["groupMap"] = groupMap
            return returnData.setData(data)
        }

    fun saveSearchScope(postData: String?): ReturnData {
        val returnData = ReturnData()
        postData ?: return returnData.setErrorMsg("数据不能为空")
        val scope = GSON.fromJsonObject<Map<String, String>>(postData).getOrNull()
            ?.get("scope")?.trim() ?: ""
        AppConfig.searchScope = scope
        // 单分组时同步 searchGroup（App 端换源等功能会用到）
        AppConfig.searchGroup =
            if (scope.isEmpty() || scope.contains(",") || scope.contains("::")) "" else scope
        return returnData.setData("保存成功")
    }

    fun saveSource(postData: String?): ReturnData {
        val returnData = ReturnData()
        postData ?: return returnData.setErrorMsg("数据不能为空")
        val bookSource = GSON.fromJsonObject<BookSource>(postData).getOrNull()
        if (bookSource != null) {
            if (TextUtils.isEmpty(bookSource.bookSourceName) || TextUtils.isEmpty(bookSource.bookSourceUrl)) {
                returnData.setErrorMsg("源名称和URL不能为空")
            } else {
                appDb.bookSourceDao.insert(bookSource)
                returnData.setData("")
            }
        } else {
            returnData.setErrorMsg("转换源失败")
        }
        return returnData
    }

    fun saveSources(postData: String?): ReturnData {
        postData ?: return ReturnData().setErrorMsg("数据为空")
        val okSources = arrayListOf<BookSource>()
        val bookSources = GSON.fromJsonArray<BookSource>(postData).getOrNull()
        if (bookSources.isNullOrEmpty()) {
            return ReturnData().setErrorMsg("转换源失败")
        }
        bookSources.forEach { bookSource ->
            if (bookSource.bookSourceName.isNotBlank()
                && bookSource.bookSourceUrl.isNotBlank()
            ) {
                appDb.bookSourceDao.insert(bookSource)
                okSources.add(bookSource)
            }
        }
        return ReturnData().setData(okSources)
    }

    fun getSource(parameters: Map<String, List<String>>): ReturnData {
        val url = parameters["url"]?.firstOrNull()
        val returnData = ReturnData()
        if (url.isNullOrEmpty()) {
            return returnData.setErrorMsg("参数url不能为空，请指定源地址")
        }
        val bookSource = appDb.bookSourceDao.getBookSource(url)
            ?: return returnData.setErrorMsg("未找到源，请检查书源地址")
        return returnData.setData(bookSource)
    }

    fun deleteSources(postData: String?): ReturnData {
        kotlin.runCatching {
            GSON.fromJsonArray<BookSource>(postData).getOrThrow().let {
                SourceHelp.deleteBookSources(it)
            }
        }.onFailure {
            return ReturnData().setErrorMsg(it.localizedMessage ?: "数据格式错误")
        }
        return ReturnData().setData("已执行"/*okSources*/)
    }
}
