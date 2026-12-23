<template>
  <div :class="{ 'index-wrapper': true, night: isNight, day: !isNight }">
    <!-- 返回主页（旧版 Legado web 导航页 index.html） -->
    <a class="home-link" href="/index.html" title="返回主页">⌂ 返回主页</a>
    <div class="navigation-wrapper">
      <div class="navigation-title-wrapper">
        <div class="navigation-title">阅读</div>
        <div class="navigation-sub-title">清风不识字，何故乱翻书</div>
      </div>
      <div class="search-wrapper">
        <el-input
          placeholder="搜索书籍，在线书籍自动加入书架"
          v-model="searchWord"
          class="search-input"
          :prefix-icon="SearchIcon"
          @keyup.enter="searchBook"
        >
        </el-input>
        <!-- 书源分组筛选：勾选分组后，书架只显示该分组书籍，搜索也只在该分组书源内进行 -->
        <div
          class="group-btn"
          :class="{ active: !!currentScope }"
          :title="currentScope || '全部书源'"
          @click="openGroupDialog"
        >
          {{ scopeBtnText }}
        </div>
      </div>
      <div class="bottom-wrapper">
        <div class="recent-wrapper">
          <div class="recent-title">最近阅读</div>
          <div class="reading-recent">
            <el-tag
              :type="
                readingRecent.name == '尚无阅读记录' ? 'warning' : 'primary'
              "
              class="recent-book"
              size="large"
              @click="
                toDetail(
                  readingRecent.bookUrl,
                  readingRecent.name,
                  readingRecent.author,
                  readingRecent.chapterIndex,
                  readingRecent.chapterPos,
                  readingRecent.isSeachBook,
                  true,
                )
              "
              :class="{ 'no-point': readingRecent.bookUrl == '' }"
            >
              {{ readingRecent.name }}
            </el-tag>
          </div>
        </div>
        <div class="setting-wrapper">
          <div class="setting-title">基本设定</div>
          <div class="setting-item">
            <el-tag
              :type="connectType"
              size="large"
              class="setting-connect"
              :class="{ 'no-point': newConnect }"
              @click="setLegadoRetmoteUrl"
            >
              {{ connectStatus }}
            </el-tag>
          </div>
        </div>
      </div>
      <div class="bottom-icons">
        <a
          href="https://github.com/gedoor/legado_web_bookshelf"
          target="_blank"
        >
          <div class="bottom-icon">
            <img :src="githubUrl" alt="" />
          </div>
        </a>
      </div>
    </div>
    <div class="shelf-wrapper" ref="shelfWrapper">
      <book-items
        :books="books"
        @bookClick="handleBookClick"
        @removeBook="handleRemoveBook"
        :isSearch="isSearching"
      ></book-items>
    </div>
  </div>
    <!-- 书源分组筛选：多选分组，保存到 AppConfig.searchScope，与手机端 App 同源 -->
    <el-dialog
      v-model="groupDialogVisible"
      title="书源分组"
      width="440px"
      append-to-body
      class="group-dialog"
    >
      <div class="group-tools">
        <el-button link type="primary" @click="checkAllGroups">全选</el-button>
        <el-button link @click="clearAllGroups">清空</el-button>
        <span class="group-count">
          已选 {{ groupKeys.length }} / {{ groupOptions.length }}
        </span>
      </div>
      <div class="group-list">
        <label v-for="g in groupOptions" :key="g" class="group-item">
          <input type="checkbox" :value="g" v-model="groupKeys" />
          <span class="group-name">{{ g }}</span>
        </label>
        <div v-if="!groupOptions.length" class="group-empty">
          没有可用分组：请先给「已启用」的书源填上分组
        </div>
      </div>
      <div class="group-tip">
        当前保存的搜索范围：<b>{{ currentScope || '全部书源' }}</b>
        <span class="build-tag">build {{ BUILD_TAG }}</span>
        <br />
        与手机端 App「搜索范围」共用同一份配置：这里选定后，网页搜索和 App 搜索都只在这些分组内进行。
      </div>
      <template #footer>
        <div class="scope-footer">
          <el-button link type="primary" @click="applyAllSources">
            全部书源
          </el-button>
          <div class="scope-footer-right">
            <el-button @click="groupDialogVisible = false">取消</el-button>
            <el-button type="primary" @click="applyScope">确定</el-button>
          </div>
        </div>
      </template>
    </el-dialog>

</template>

<script setup lang="ts">
import '@/assets/bookshelf.css'
import '@/assets/fonts/shelffont.css'
import { useBookStore } from '@/store'
import githubUrl from '@/assets/imgs/github.png'
import { useLoading } from '@/hooks/loading'
import { Search as SearchIcon } from '@element-plus/icons-vue'
import { baseURL_localStorage_key } from '@/api/axios'
import API, {
  legado_http_entry_point,
  parseLeagdoHttpUrlWithDefault,
  setApiEntryPoint,
} from '@api'
import { validatorHttpUrl } from '@/utils/utils'
import type { Book, SeachBook } from '@/book'
import type { webReadConfig } from '@/web'

const store = useBookStore()
const isNight = computed(() => store.isNight)

/** shortcuts of `store.setConfig` */
const applyReadConfig = (config?: webReadConfig) => {
  try {
    if (config !== undefined) store.setConfig(config)
  } catch {
    ElMessage.info('阅读界面配置解析错误')
  }
}

const readingRecent = ref<typeof store.readingBook>({
  name: '尚无阅读记录',
  author: '',
  bookUrl: '',
  chapterIndex: 0,
  chapterPos: 0,
  isSeachBook: false,
})

const shelfWrapper = ref<HTMLElement>()
//const shelfWrapper = useTemplateRef<HTMLElement>("shelfWrapper")
const { showLoading, closeLoading, loadingWrapper, isLoading } = useLoading(
  shelfWrapper,
  '正在获取书籍信息',
)

// 书架书籍和在线书籍搜索
const books = shallowRef<Book[] | SeachBook[]>([])
const shelf = computed(() => store.shelf)
const searchWord = ref('')
const isSearching = ref(false)

// ===== 书源分组筛选（只做分组，与 App 的 AppConfig.searchScope 同源） =====
const BUILD_TAG = '122327'
const currentScope = ref('') // 空=全部书源，"a,b"=多分组
const groupDialogVisible = ref(false)
const groupKeys = ref<string[]>([]) // 勾选的分组名
const groupOptions = ref<string[]>([]) // 可选分组（启用书源的分组）
// 书源地址 -> 所属分组名列表（书架按分组过滤用，后端只给 url:分组 映射）
const sourceGroupMap = ref<Record<string, string[]>>({})

const scopeBtnText = computed(() => {
  const scope = currentScope.value
  if (!scope) return '全部书源'
  // 兼容手机端保存的“单书源”scope，按钮上统一显示为“书源”
  if (scope.includes('::')) return '书源'
  const count = scope.split(',').filter(Boolean).length
  return count ? `分组(${count})` : '全部书源'
})

const openGroupDialog = () => {
  const scope = currentScope.value
  groupKeys.value = scope.includes('::')
    ? []
    : scope
        .split(',')
        .map(item => item.trim())
        .filter(Boolean)
  groupDialogVisible.value = true
}
const checkAllGroups = () => {
  groupKeys.value = [...groupOptions.value]
}
const clearAllGroups = () => {
  groupKeys.value = []
}

/** 一次轻量请求：当前 scope + 分组列表 + 书源→分组映射 */
const loadScopeData = async () => {
  try {
    const res: any = await API.getSearchScope()
    const payload = res?.data?.data || {}
    currentScope.value = payload.scope || ''
    if (Array.isArray(payload.groups)) groupOptions.value = payload.groups
    const rawMap = payload.groupMap
    if (rawMap && typeof rawMap === 'object') {
      const map: Record<string, string[]> = {}
      Object.keys(rawMap).forEach(url => {
        const groups = String(rawMap[url] || '')
          .split(/[,，]/)
          .map(g => g.trim())
          .filter(Boolean)
        if (groups.length) map[url] = groups
      })
      sourceGroupMap.value = map
    }
  } catch {
    currentScope.value = ''
  }
}

const saveScope = async (scope: string) => {
  groupDialogVisible.value = false
  isSearching.value = false
  searchWord.value = ''
  try {
    const res: any = await API.saveSearchScope(scope)
    const isSuccess = res?.data?.isSuccess === true
    // 回读后端实际存下的值，避免“看起来成功其实没写进去”
    let saved = scope
    try {
      const check: any = await API.getSearchScope()
      saved = check?.data?.data?.scope ?? ''
    } catch {
      saved = scope
    }
    currentScope.value = saved
    if (!isSuccess) {
      ElMessage.error(res?.data?.errorMsg || '后端拒绝保存')
      return
    }
    if (saved === scope) {
      ElMessage.success(
        scope ? `已保存：${scope.split(',').join(' / ')}` : '已保存：全部书源',
      )
    } else {
      ElMessage.warning(
        `保存结果不一致：提交「${scope || '全部书源'}」，后端实际是「${saved || '全部书源'}」`,
      )
    }
  } catch (e: any) {
    currentScope.value = scope
    ElMessage.error(`保存失败：${e?.message || '网络错误'}`)
  }
}

/** 底部「全部书源」 */
const applyAllSources = () => {
  saveScope('')
}

/** 底部「确定」：分组多选 → "a,b" */
const applyScope = () => {
  if (!groupKeys.value.length) {
    ElMessage.warning('没有勾选任何分组，将按「全部书源」保存')
  }
  saveScope(groupKeys.value.join(','))
}

/** 书籍所属分组（按书源的 bookSourceGroup 判断） */
const bookGroups = (origin?: string) =>
  (origin && sourceGroupMap.value[origin]) || []

// 按当前分组过滤书架
const shelfByGroup = computed(() => {
  const scope = currentScope.value
  if (!scope) return shelf.value
  const keys = scope.includes('::') ? [] : scope.split(',').filter(Boolean)
  if (!keys.length) return shelf.value
  return shelf.value.filter(book =>
    bookGroups(book.origin).some(group => keys.includes(group)),
  )
})

watchEffect(() => {
  if (isSearching.value && searchWord.value != '') return
  isSearching.value = false
  books.value = []
  if (searchWord.value == '') {
    books.value = shelfByGroup.value
    return
  }
  books.value = shelfByGroup.value.filter(book => {
    return (
      book.name.includes(searchWord.value) ||
      book.author.includes(searchWord.value)
    )
  })
})
//搜索在线书籍
const searchBook = () => {
  if (searchWord.value == '') return
  books.value = []
  store.clearSearchBooks()
  showLoading()
  isSearching.value = true
  API.search(
    searchWord.value,
    searcBooks => {
      if (isLoading) {
        closeLoading()
      }
      try {
        store.setSearchBooks(searcBooks)
        books.value = store.searchBooks
        //store.searchBooks.forEach((item) => books.value.push(item));
      } catch (e) {
        ElMessage.error('后端数据错误')
        throw e
      }
    },
    () => {
      closeLoading()
      if (books.value.length == 0) {
        ElMessage.info('搜索结果为空')
      }
    },
  )
}

//连接状态
const connectionStore = useConnectionStore()
const { connectStatus, connectType, newConnect } = storeToRefs(connectionStore)

const setLegadoRetmoteUrl = () => {
  ElMessageBox.prompt(
    '请输入 后端地址 ( 如：http://127.0.0.1:9527 或者通过内网穿透的地址)',
    '提示',
    {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      inputPlaceholder: legado_http_entry_point,
      inputValidator: value => validatorHttpUrl(value),
      inputErrorMessage: '输入的格式不对',
      beforeClose: (action, instance, done) => {
        if (action === 'confirm') {
          connectionStore.setNewConnect(true)
          instance.confirmButtonLoading = true
          instance.confirmButtonText = '校验中……'
          // instance.inputValue
          const url = new URL(instance.inputValue).toString()
          API.getReadConfig(url)
            .then(function (config) {
              connectionStore.setNewConnect(false)
              applyReadConfig(config)
              instance.confirmButtonLoading = false
              store.clearSearchBooks()
              setApiEntryPoint(...parseLeagdoHttpUrlWithDefault(url))
              if (url === location.origin) {
                localStorage.removeItem(baseURL_localStorage_key)
              } else {
                localStorage.setItem(baseURL_localStorage_key, url)
              }
              store.loadBookShelf()
              done()
            })
            .catch(function (error) {
              connectionStore.setNewConnect(false)
              instance.confirmButtonLoading = false
              instance.confirmButtonText = '确定'
              throw error
            })
        } else {
          done()
        }
      },
    },
  )
}

// 从书架移除书籍：只删书架记录和目录，不动书源
const handleRemoveBook = async (book: SeachBook | Book) => {
  try {
    await ElMessageBox.confirm(`确定从书架移除《${book.name}》吗？`, '移除书籍', {
      confirmButtonText: '移除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return // 用户取消
  }
  try {
    const { data } = await API.deleteBook(book as Book)
    if (!data.isSuccess) {
      ElMessage.error(data.errorMsg || '移除失败')
      return
    }
    // 先本地剔除保证界面即时反馈，再重新拉一次书架与服务端对齐
    books.value = (books.value as Book[]).filter(
      item => item.bookUrl !== book.bookUrl,
    )
    await store.loadBookShelf()
    ElMessage.success('已从书架移除')
  } catch (e) {
    ElMessage.error('移除失败：' + (e as Error).message)
  }
}

const router = useRouter()
const handleBookClick = async (book: SeachBook | Book) => {
  // 判断是否为 searchBook
  const isSeachBook = 'respondTime' in book
  if (isSeachBook) {
    await API.saveBook(book)
  }
  const {
    bookUrl,
    name,
    author,
    // @ts-expect-error: descruct with default value
    durChapterIndex = 0,
    // @ts-expect-error: descruct with default value
    durChapterPos = 0,
  } = book

  toDetail(bookUrl, name, author, durChapterIndex, durChapterPos, isSeachBook)
}
const toDetail = (
  bookUrl: string,
  bookName: string,
  bookAuthor: string,
  chapterIndex: number,
  chapterPos: number,
  isSeachBook: boolean | undefined = false,
  fromReadRecentClick = false,
) => {
  if (bookName === '尚无阅读记录') return
  // 最近书籍不再书架上 自动搜索
  if (
    fromReadRecentClick &&
    shelf.value.every(book => book.bookUrl !== bookUrl)
  ) {
    searchWord.value = bookName
    searchBook()
    return
  }
  sessionStorage.setItem('bookUrl', bookUrl)
  sessionStorage.setItem('bookName', bookName)
  sessionStorage.setItem('bookAuthor', bookAuthor)
  sessionStorage.setItem('chapterIndex', String(chapterIndex))
  sessionStorage.setItem('chapterPos', String(chapterPos))
  sessionStorage.setItem('isSeachBook', String(isSeachBook))
  readingRecent.value = {
    name: bookName,
    author: bookAuthor,
    bookUrl,
    chapterIndex,
    chapterPos,
    isSeachBook,
  }
  localStorage.setItem('readingRecent', JSON.stringify(readingRecent.value))
  router.push({
    path: '/chapter',
  })
}

const loadShelf = async () => {
  await store.loadWebConfig()
  await store.saveBookProgress()
  //确保各种网络情况下同步请求先完成
  // 搜索范围与书架并行请求，缩短首屏等待
  const scopeTask = loadScopeData()
  await store.loadBookShelf()
  await scopeTask
}

onMounted(() => {
  //获取最近阅读书籍
  const readingRecentStr = localStorage.getItem('readingRecent')
  if (readingRecentStr != null) {
    readingRecent.value = JSON.parse(readingRecentStr)
    if (typeof readingRecent.value.chapterIndex == 'undefined') {
      readingRecent.value.chapterIndex = 0
    }
  }
  console.log('bookshelf mounted')
  loadingWrapper(loadShelf())
})
</script>

<style lang="scss" scoped>
.index-wrapper {
  height: 100%;
  width: 100%;
  display: flex;
  flex-direction: row;

  .search-wrapper {
    display: flex;
    align-items: center;
    gap: 6px;
  }
  .search-wrapper {
    .search-input {
      flex: 1;
      min-width: 0;
    }
  }
  .group-btn {
    flex: 0 0 auto;
    width: 84px;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    box-sizing: border-box;
    text-align: center;
    height: 32px;
    line-height: 32px;
    padding: 0 10px;
    border-radius: 6px;
    font-size: 12px;
    color: var(--el-text-color-regular);
    background: var(--el-fill-color-light);
    border: 1px solid var(--el-border-color);
    cursor: pointer;
    user-select: none;
    white-space: nowrap;
    transition: all 0.2s;

    &.active {
      color: #fff;
      background: var(--el-color-primary);
      border-color: var(--el-color-primary);
    }
  }
  .home-link {
    position: fixed;
    bottom: 18px;
    right: 14px;
    z-index: 999;
    padding: 5px 12px;
    border-radius: 999px;
    font-size: 13px;
    color: #fff;
    background: rgba(64, 128, 255, 0.9);
    box-shadow: 0 2px 8px rgba(0, 0, 0, 0.18);
    text-decoration: none;

    &:active {
      opacity: 0.75;
    }
  }
  .navigation-wrapper {
    width: 260px;
    min-width: 260px;
    padding: 48px 36px;
    background-color: #f7f7f7;

    .navigation-title {
      font-size: 24px;
      font-weight: 500;
      font-family: FZZCYSK;
    }

    .navigation-sub-title {
      font-size: 16px;
      font-weight: 300;
      font-family: FZZCYSK;
      margin-top: 16px;
      color: #b1b1b1;
    }

    .search-wrapper {
      .search-input {
        border-radius: 50%;
        margin-top: 24px;

        :deep(.el-input__wrapper) {
          border-radius: 50px;
          border-color: #e3e3e3;
        }
      }
    }

    .bottom-wrapper {
      display: flex;
      flex-direction: column;
    }

    .recent-wrapper {
      margin-top: 36px;

      .recent-title {
        font-size: 14px;
        color: #b1b1b1;
        font-family: FZZCYSK;
      }

      .reading-recent {
        margin: 18px 0;

        .recent-book {
          font-size: 10px;
          /*           // font-weight: 400;
          // margin: 12px 0;
          // font-weight: 500;
          // color: #6B7C87; */
          cursor: pointer;
          /*           // padding: 6px 18px; */
        }
      }
    }

    .setting-wrapper {
      margin-top: 36px;

      .setting-title {
        font-size: 14px;
        color: #b1b1b1;
        font-family: FZZCYSK;
      }

      .no-point {
        pointer-events: none;
      }

      .setting-connect {
        font-size: 8px;
        margin-top: 16px;
        /*         // color: #6B7C87; */
        cursor: pointer;
      }
    }

    .bottom-icons {
      position: fixed;
      bottom: 0;
      height: 120px;
      width: 260px;
      align-items: center;
      display: flex;
      flex-direction: row;
    }
  }

  .shelf-wrapper {
    padding: 48px 48px;
    width: 100%;
    display: flex;
    flex-direction: column;
    box-sizing: border-box;
    overflow: hidden;
  }
}

@media screen and (max-width: 750px) {
  .index-wrapper {
    overflow-x: hidden;
    flex-direction: column;

    .navigation-wrapper {
      padding: 20px 24px;
      box-sizing: border-box;
      width: 100%;

      .navigation-title-wrapper {
        white-space: nowrap;
        display: flex;
        justify-content: space-between;
        align-items: flex-end;
      }

      .bottom-wrapper {
        flex-direction: row;

        > * {
          flex-grow: 1;
          margin-top: 18px;

          .reading-recent,
          .setting-item {
            margin-bottom: 0px;
          }
        }
      }

      .bottom-icons {
        display: none;
      }
    }

    .shelf-wrapper {
      padding: 0;
      flex-grow: 1;

      :deep(.el-loading-spinner) {
        display: none;
      }
    }
  }
}

.night {
  .navigation-wrapper {
    background-color: #454545;

    .navigation-title {
      color: #aeaeae;
    }

    .search-wrapper {
      .search-input {
        .el-input__wrapper {
          background-color: #454545;
        }

        .el-input__inner {
          color: #b1b1b1;
        }
      }
    }
  }

  :deep(.shelf-wrapper) {
    background-color: #161819;
  }
}
</style>
<style lang="scss">
/* 分组弹窗通过 teleport 渲染到 body，需用非 scoped 样式 */
.group-dialog {
  .group-item {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    padding: 5px 2px;
    cursor: pointer;
    font-size: 14px;
    line-height: 1.4;

    input {
      width: 16px;
      height: 16px;
      accent-color: var(--el-color-primary);
      flex-shrink: 0;
      cursor: pointer;
    }
  }
  .group-name {
    word-break: break-all;
  }
  .build-tag {
    margin-left: 8px;
    font-size: 11px;
    opacity: 0.6;
  }
  .scope-footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }
  .scope-footer-right {
    display: flex;
    gap: 8px;
  }
  .group-tools {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 8px;
  }
  .group-count {
    margin-left: auto;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }
  .group-list {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 6px;
    max-height: 320px;
    overflow-y: auto;
    padding: 6px 2px;
  }
  .group-empty {
    padding: 16px 0;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }
  .group-tip {
    margin-top: 10px;
    font-size: 12px;
    line-height: 1.5;
    color: var(--el-text-color-secondary);
  }
}
</style>
