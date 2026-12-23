<template>
  <div v-if="!mediaType && !mediaStatus" class="tts-bar">
    <button class="tts-btn" :class="{ playing }" @click="toggleTts">
      {{ playing ? '■ 停止' : '▶ 听书' }}
    </button>
    <span v-if="ttsStatus" class="tts-status">{{ ttsStatus }}</span>
  </div>
  <audio ref="audioRef" @ended="onSegmentEnded" @error="onAudioError"></audio>
  <div class="title" data-chapterpos="0" ref="titleRef">{{ title }}</div>
  <div v-if="mediaType || mediaStatus || externalUrl" class="media-card">
    <div class="media-label">
      {{
        mediaType === 'video'
          ? '🎬 本章为视频内容'
          : mediaType === 'audio'
            ? '🎧 本章为音频内容'
            : '🎬 本章为 m3u8 流媒体'
      }}
    </div>
    <audio
      v-if="mediaType === 'audio'"
      ref="mediaPlayerRef"
      class="media-player"
      controls
      preload="metadata"
      :src="mediaSrc"
      @ended="onMediaEnded"
      @error="onMediaError"
    ></audio>
    <video
      v-else-if="mediaType === 'video'"
      class="media-player"
      controls
      preload="metadata"
      playsinline
      :src="mediaSrc"
      @ended="onMediaEnded"
      @error="onMediaError"
    ></video>
    <div v-if="externalUrl" class="media-actions">
      <button class="media-action" @click="openExternal">🌐 在浏览器打开</button>
      <button class="media-action" @click="copyExternal">
        {{ copied ? '✓ 已复制' : '📋 复制链接' }}
      </button>
    </div>
    <div v-if="externalUrl" class="media-tip">
      Chrome 无法直接播 m3u8。可换夸克 / UC / QQ 等支持 HLS
      的浏览器打开，或用 VLC 播放复制出来的地址。
    </div>
    <div class="media-foot">
      <button class="media-continuous" @click="toggleContinuous">
        {{ store.mediaContinuous ? '连续播放：开' : '连续播放：关' }}
      </button>
      <span v-if="mediaStatus" class="media-status">{{ mediaStatus }}</span>
    </div>
  </div>
  <div
    v-for="(para, index) in visibleContents"
    :key="index"
    ref="paragraphRef"
    :data-chapterpos="chapterPos[index]"
  >
    <img
      class="full"
      v-if="/^\s*<img[^>]*src[^>]+>$/.test(String(para))"
      :src="getImageSrc(para)"
      @error.once="proxyImage"
      loading="lazy"
    />
    <p v-else :style="{ fontFamily, fontSize }" v-html="replaceImage(para)" @error.capture="handleImgLoadError" />
  </div>
</template>

<script setup lang="ts">
import { isLegadoUrl, lazyRegex } from '@/utils/utils'
import API from '@api'
import jump from '@/plugins/jump'
import type { webReadConfig } from '@/web'

const store = useBookStore()
const readWidth = computed(() => store.config.readWidth)
const lineImgWidth = computed(() => store.config.fontSize * 2)
const bookUrl = computed(() => store.readingBook.bookUrl)

const props = defineProps<{
  chapterIndex: number
  contents: Array<string>
  title: string
  spacing: webReadConfig['spacing']
  fontFamily: string
  fontSize: string
}>()

const imgPatternStr = '<img[^>]*src=[\'"]([^\'"]*(?:[\'"][^>]+\\})?)[\'"][^>]*>'
const imgPattern = lazyRegex(imgPatternStr)
const imgPatternAll = lazyRegex(imgPatternStr, 'g')
const imgDataUrlPattern = lazyRegex('data:image[^;]+;base64,[^,]{39,}')

const replaceImage = (content: string) => {
  return content.replace(imgPatternAll(), (match, src) => {
    const dataUrl = src.match(imgDataUrlPattern())
    if (dataUrl) {
      return dataUrl[0]
    }
    if (isLegadoUrl(src)) {
      const proxySrc = API.getProxyImageUrl(
        bookUrl.value,
        src,
        lineImgWidth.value,
      )
      return match.replace(src, proxySrc)
    }
    return match
  })
}

const getImageSrc = (content: string) => {
  const src = content.match(imgPattern())![1] //reg tested in template
  const dataUrl = src.match(imgDataUrlPattern())
  if (dataUrl) {
      return dataUrl[0] //现成的base64图片，去掉阅读格式后缀
  }
  if (isLegadoUrl(src))
    return API.getProxyImageUrl(
      bookUrl.value,
      src,
      readWidth.value,
    )
  return src
}
const proxyImage = (event: Event) => {
  /* 获取IMG标签原始的src
    <img src="/test" />
    假设location.href = http://example.com
    event.target.src 返回 http://example.com/test
    (event.target as HTMLImageElement)?.getAttribute("src")  返回/test
  */
  const src = (event.target as HTMLImageElement)?.getAttribute("src")
  if (src != null && src.length > 0) {
    (event.target as HTMLImageElement).src = API.getProxyImageUrl(
      bookUrl.value,
      src,
      readWidth.value,
    )
  }
}

/**
 * 处理传入的IMG标签错误事件，自动替换图片的代理链接
 */
const handleImgLoadError = (event: Event) => {
  const target = event.target
  if (target instanceof HTMLImageElement) {
    const srcUrl = target.getAttribute("src")
    console.log(
      "[ChapterContent]: IMG Load Error, replace src:",
      srcUrl,
      "=>",
      API.getProxyImageUrl(
        bookUrl.value,
        srcUrl ?? "",
        readWidth.value,
      )
    )
    proxyImage(event)
  }
}

const calculateWordCount = (paragraph: string) => {
  //内嵌图片文字为1
  const imagePlaceHolder = ' '
  return paragraph.replace(imgPatternAll(), imagePlaceHolder).length
}
const chapterPos = computed(() => {
  let pos = -1
  return Array.from(props.contents, content => {
    pos += calculateWordCount(content) + 1 //计算上一段的换行符
    return pos
  })
})

const titleRef = ref<HTMLElement>()
const paragraphRef = ref<HTMLParagraphElement[]>()
const scrollToReadedLength = (length: number) => {
  if (length === 0) return
  const paragraphIndex = chapterPos.value.findIndex(
    wordCount => wordCount >= length,
  )
  if (paragraphIndex === -1) return
  nextTick(() => {
    jump(paragraphRef.value![paragraphIndex], {
      duration: 0,
    })
  })
}
defineExpose({
  scrollToReadedLength,
})
let intersectionObserver: IntersectionObserver | null = null
const emit = defineEmits(['readedLengthChange', 'mediaEnded'])

/* ---------------- 网页听书（内置 Edge 引擎，走 /tts 接口） ---------------- */
// 音色可选：晓晓 / 晓辰 / 晓伊 / 云扬 / 云希 / 云健
const TTS_VOICE = '云希'
const TTS_SPEED = 10 // 10 为正常语速，数值越大越快
const TTS_MAX_LEN = 700 // 单段最大字数，Bing 单次合成有上限

const audioRef = ref<HTMLAudioElement>()
const playing = ref(false)
const ttsStatus = ref('')
let ttsSegments: string[] = []
let ttsIndex = 0
let ttsStopped = false
let ttsObjectUrl: string | null = null

const htmlToText = (html: string) =>
  html
    .replace(/<[^>]*>/g, '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/\s+\n/g, '\n')
    .trim()

const buildTtsSegments = (): string[] => {
  const fullText = [props.title, ...props.contents]
    .map(htmlToText)
    .filter(text => text.length > 0)
    .join('\n')
  const result: string[] = []
  let buffer = ''
  for (const sentence of fullText.split(/(?<=[。！？；!?;])/)) {
    if (sentence.length > TTS_MAX_LEN) {
      if (buffer) {
        result.push(buffer)
        buffer = ''
      }
      for (let i = 0; i < sentence.length; i += TTS_MAX_LEN) {
        result.push(sentence.slice(i, i + TTS_MAX_LEN))
      }
      continue
    }
    if (buffer.length + sentence.length > TTS_MAX_LEN) {
      result.push(buffer)
      buffer = ''
    }
    buffer += sentence
  }
  if (buffer.trim()) result.push(buffer)
  return result.filter(segment => segment.trim().length > 0)
}

const releaseAudio = () => {
  const audio = audioRef.value
  if (audio) {
    audio.pause()
    audio.removeAttribute('src')
    audio.load()
  }
  if (ttsObjectUrl) {
    URL.revokeObjectURL(ttsObjectUrl)
    ttsObjectUrl = null
  }
}

const stopTts = () => {
  ttsStopped = true
  playing.value = false
  ttsStatus.value = ''
  releaseAudio()
}

const playNextSegment = async () => {
  if (ttsStopped || ttsIndex >= ttsSegments.length) {
    stopTts()
    return
  }
  ttsStatus.value = `合成中 ${ttsIndex + 1}/${ttsSegments.length}`
  try {
    const params = new URLSearchParams({
      voice: TTS_VOICE,
      speed: String(TTS_SPEED),
      text: ttsSegments[ttsIndex],
    })
    const response = await fetch(`/tts?${params.toString()}`)
    if (!response.ok) throw new Error(`HTTP ${response.status}`)
    const contentType = response.headers.get('content-type') ?? ''
    if (contentType.includes('json')) {
      const payload = (await response.json()) as { errorMsg?: string }
      throw new Error(payload.errorMsg ?? '合成失败')
    }
    const blob = await response.blob()
    if (ttsStopped) return
    if (ttsObjectUrl) URL.revokeObjectURL(ttsObjectUrl)
    ttsObjectUrl = URL.createObjectURL(blob)
    const audio = audioRef.value
    if (!audio) return
    audio.src = ttsObjectUrl
    await audio.play()
    ttsStatus.value = `播放中 ${ttsIndex + 1}/${ttsSegments.length}`
  } catch (e) {
    ttsStatus.value = `失败：${(e as Error).message}`
    playing.value = false
  }
}

const onSegmentEnded = () => {
  ttsIndex += 1
  void playNextSegment()
}

const onAudioError = () => {
  if (!playing.value) return
  ttsStatus.value = '音频播放失败'
  playing.value = false
}

const toggleTts = () => {
  if (playing.value) {
    stopTts()
    return
  }
  ttsSegments = buildTtsSegments()
  if (ttsSegments.length === 0) return
  ttsIndex = 0
  ttsStopped = false
  playing.value = true
  void playNextSegment()
}
/* -------------------------------------------------------------------------- */

/* ---------------- 音视频章节（地址由后端 /getMediaUrl 解析，播放走 /media 代理） ---------------- */
const AUDIO_EXT_PATTERN = /\.(mp3|m4a|aac|wav|flac|ogg|opus)(\?|#|$)/i
const VIDEO_EXT_PATTERN = /\.(mp4|webm|mkv|mov|m4v)(\?|#|$)/i
const HLS_EXT_PATTERN = /\.m3u8(\?|#|$)/i
const BOOK_TYPE_AUDIO = 32 // 与常量 BookType.audio 保持一致
const BOOK_TYPE_VIDEO = 4 // 与常量 BookType.video 保持一致

const mediaType = ref<'audio' | 'video' | ''>('')
const mediaUrl = ref('')
const mediaSrc = ref('')
const mediaStatus = ref('')
// m3u8 这类浏览器放不了的流，给出外部打开 / 复制链接的出口
const externalUrl = ref('')
const copied = ref(false)
let mediaFallbackTried = false
let mediaReqId = 0

const applyMedia = (type: 'audio' | 'video', url: string) => {
  mediaType.value = type
  mediaUrl.value = url
  mediaSrc.value = API.getProxyMediaUrl(bookUrl.value, url)
  mediaFallbackTried = false
}

const clearMedia = () => {
  mediaType.value = ''
  mediaUrl.value = ''
  mediaSrc.value = ''
  externalUrl.value = ''
  copied.value = false
  mediaFallbackTried = false
}

// 后端解析不出来时，退回"正文里能直接认出媒体链接"的兜底判断
const guessMediaFromContent = (): { type: 'audio' | 'video'; url: string } | null => {
  const raw = props.contents.join('\n').trim()
  if (!raw) return null
  const urls = raw.match(/https?:\/\/[^\s<>"')]+/gi)
  if (!urls) return null
  const bookType = Number(
    (store.readingBook as unknown as { type?: number })?.type ?? 0,
  )
  if ((bookType & BOOK_TYPE_AUDIO) === BOOK_TYPE_AUDIO) {
    return { type: 'audio', url: urls[0] }
  }
  if ((bookType & BOOK_TYPE_VIDEO) === BOOK_TYPE_VIDEO) {
    return { type: 'video', url: urls[0] }
  }
  const video = urls.find(url => VIDEO_EXT_PATTERN.test(url))
  if (video) return { type: 'video', url: video }
  const audio = urls.find(url => AUDIO_EXT_PATTERN.test(url))
  if (audio) return { type: 'audio', url: audio }
  return null
}

const loadMedia = async () => {
  const reqId = ++mediaReqId
  clearMedia()
  mediaStatus.value = ''
  try {
    const { data } = await API.getMediaUrl(bookUrl.value, props.chapterIndex)
    if (reqId !== mediaReqId) return
    if (data.isSuccess && data.data?.url) {
      const { type, url } = data.data
      if (HLS_EXT_PATTERN.test(url)) {
        // 浏览器内核放不了 HLS，给外部出口
        externalUrl.value = url
        mediaStatus.value = 'm3u8 需要支持 HLS 的浏览器或播放器'
        return
      }
      applyMedia(type, url)
      return
    }
  } catch {
    // 后端不可用时继续走兜底判断
  }
  if (reqId !== mediaReqId) return
  const guessed = guessMediaFromContent()
  if (guessed) applyMedia(guessed.type, guessed.url)
}

watch(
  [() => props.chapterIndex, () => props.contents],
  () => {
    void loadMedia()
  },
  { immediate: true },
)

// 代理失败（源站不认代理的 header）时退回浏览器直连再试一次
const onMediaError = () => {
  if (!mediaUrl.value) return
  if (!mediaFallbackTried && mediaSrc.value !== mediaUrl.value) {
    mediaFallbackTried = true
    mediaSrc.value = mediaUrl.value
    mediaStatus.value = '代理失败，已切换为直连'
    return
  }
  mediaStatus.value = '加载失败：可能是防盗链限制或链接已失效'
}

const visibleContents = computed(() => {
  const url = mediaUrl.value
  if (!url) return props.contents
  return props.contents
    .map(para => para.replace(url, ''))
    .filter(para => htmlToText(para).length > 0)
})

/* ---- 浏览器放不了的流：外部打开 / 复制链接 ---- */
const openExternal = () => {
  if (!externalUrl.value) return
  window.open(externalUrl.value, '_blank', 'noopener,noreferrer')
}

const copyExternal = async () => {
  const url = externalUrl.value
  if (!url) return
  try {
    await navigator.clipboard.writeText(url)
    copied.value = true
    setTimeout(() => (copied.value = false), 1500)
  } catch {
    // 非 https 环境浏览器不给剪贴板权限，用兼容方案
    const input = document.createElement('textarea')
    input.value = url
    document.body.appendChild(input)
    input.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(input)
    copied.value = ok
    if (!ok) mediaStatus.value = '复制失败，请长按链接手动复制'
    else setTimeout(() => (copied.value = false), 1500)
  }
}

/* ---- 连续播放：本章播完自动进下一章 ---- */
const mediaPlayerRef = ref<HTMLAudioElement>()

const toggleContinuous = () => {
  store.mediaContinuous = !store.mediaContinuous
  try {
    localStorage.setItem('media_continuous', store.mediaContinuous ? '1' : '0')
  } catch {
    // 隐私模式下 localStorage 可能不可用，忽略
  }
  mediaStatus.value = store.mediaContinuous ? '' : '本章播完将停止'
}

const onMediaEnded = () => {
  if (!store.mediaContinuous) return
  emit('mediaEnded', props.chapterIndex)
}

// 连续播放链：切到下一章后，新播放器自动起播（只在这一条链里生效，手动翻章不会自动响）
watch(mediaSrc, async src => {
  if (!src || !store.mediaPendingAutoplay) return
  store.mediaPendingAutoplay = false
  await nextTick()
  const player = mediaPlayerRef.value
  if (!player) return
  try {
    await player.play()
    mediaStatus.value = ''
  } catch {
    mediaStatus.value = '浏览器拦截了自动播放，请手动点一下播放'
  }
})
/* -------------------------------------------------------------------------- */

onMounted(() => {
  intersectionObserver = new IntersectionObserver(
    entries => {
      for (const { target, isIntersecting } of entries) {
        if (isIntersecting) {
          emit(
            'readedLengthChange',
            props.chapterIndex,
            parseInt((target as HTMLElement).dataset.chapterpos as string),
          )
        }
      }
    },
    {
      rootMargin: `0px 0px -${window.innerHeight - 24}px 0px`,
    },
  )
  intersectionObserver.observe(titleRef.value!)
  paragraphRef.value?.forEach(element => {
    intersectionObserver!.observe(element)
  })
})

onUnmounted(() => {
  stopTts()
  intersectionObserver?.disconnect()
  intersectionObserver = null
})
</script>

<style lang="scss" scoped>
.title {
  margin-bottom: 57px;
  font:
    24px / 32px PingFangSC-Regular,
    HelveticaNeue-Light,
    'Helvetica Neue Light',
    'Microsoft YaHei',
    sans-serif;
}

p {
  display: block;
  word-wrap: break-word;
  /*   word-break: break-all; */
  letter-spacing: calc(v-bind('props.spacing.letter') * 1em);
  line-height: calc(1 + v-bind('props.spacing.line'));
  margin: calc(v-bind('props.spacing.paragraph') * 1em) 0;

  :deep(img) {
    height: 1em;
  }
}

.full {
  display: block;
  width: 100%;
}

.tts-bar {
  position: fixed;
  right: 16px;
  bottom: 88px;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 8px;
}

.tts-btn {
  border: none;
  border-radius: 999px;
  padding: 8px 16px;
  font-size: 14px;
  color: #fff;
  background: rgba(64, 128, 255, 0.9);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.2);
  cursor: pointer !important;

  &.playing {
    background: rgba(255, 96, 96, 0.9);
  }
}

.tts-status {
  font-size: 12px;
  color: #666;
  background: rgba(255, 255, 255, 0.85);
  border-radius: 6px;
  padding: 2px 6px;
}

.media-card {
  margin: 16px 0 24px;
  padding: 14px 16px;
  border-radius: 12px;
  background: rgba(64, 128, 255, 0.08);
  border: 1px solid rgba(64, 128, 255, 0.2);
}

.media-label {
  font-size: 13px;
  color: #407fff;
  margin-bottom: 10px;
}

.media-player {
  width: 100%;
  display: block;
}

.media-status {
  font-size: 12px;
  color: #d9534f;
}

.media-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
}

.media-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 4px;
}

.media-action {
  border: 1px solid rgba(64, 128, 255, 0.45);
  background: rgba(64, 128, 255, 0.1);
  color: #407fff;
  font-size: 13px;
  padding: 6px 14px;
  border-radius: 8px;
  cursor: pointer !important;
  white-space: nowrap;

  &:hover {
    background: rgba(64, 128, 255, 0.2);
  }
}

.media-tip {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.6;
  color: #7a8290;
}

.media-continuous {
  border: 1px solid rgba(64, 128, 255, 0.45);
  background: rgba(255, 255, 255, 0.9);
  color: #407fff;
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 999px;
  cursor: pointer !important;
  white-space: nowrap;

  &:hover {
    background: rgba(64, 128, 255, 0.12);
  }
}
</style>
