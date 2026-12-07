<template>
  <template v-if="!pet.hidden">
    <div
      ref="petRef"
      class="web-pet"
      :class="[
        `is-${visualState}`, `mood-${mood}`,
        { 'is-sway': visualState === 'idle', 'is-docked': !!docked, [`dock-${docked}`]: !!docked }
      ]"
      :style="{ left: displayX + 'px', top: y + 'px' }"
      @pointerenter="onEnter"
      @pointerleave="onLeave"
      @pointerdown="onDown"
      @contextmenu.prevent
    >
      <transition name="bubble">
        <div v-if="bubbleText" class="pet-bubble">{{ bubbleText }}</div>
      </transition>

      <!-- 悬浮时露出的两个小开关：提醒 / 隐藏（触屏用长按菜单） -->
      <div v-if="controlsVisible && !menuVisible" class="pet-tools" @pointerdown.stop @click.stop>
        <button
          class="pet-tool"
          :title="pet.reminderEnabled ? '关闭写日记催促' : '开启写日记催促'"
          @click="toggleReminder"
        >
          <AppIcon :name="pet.reminderEnabled ? 'check-circle' : 'ban'" :size="14" />
        </button>
        <button class="pet-tool" title="隐藏桌宠（双击宠物可直接去写日记）" @click="hidePet">
          <AppIcon name="eye" :size="14" />
        </button>
      </div>

      <!-- 长按 0.6 秒弹出的菜单（触屏主要入口，PC 也能用） -->
      <div v-if="menuVisible" class="pet-menu" @pointerdown.stop @click.stop>
        <!-- 两个开关彻底分开：只关催促也不影响闲聊 -->
        <button class="pet-menu-item" @click="pet.setChat(!pet.chatEnabled)">
          <AppIcon :name="pet.chatEnabled ? 'check-circle' : 'ban'" :size="15" />
          <span>{{ pet.chatEnabled ? '关闭自动闲聊' : '开启自动闲聊' }}</span>
        </button>
        <button class="pet-menu-item" @click="toggleReminder">
          <AppIcon :name="pet.reminderEnabled ? 'check-circle' : 'ban'" :size="15" />
          <span>{{ pet.reminderEnabled ? '关闭写日记催促' : '开启写日记催促' }}</span>
        </button>
        <button class="pet-menu-item" @click="goWriteFromMenu">
          <AppIcon name="edit" :size="15" /><span>去写日记</span>
        </button>
        <button class="pet-menu-item" @click="hidePet">
          <AppIcon name="eye" :size="15" /><span>隐藏桌宠</span>
        </button>
      </div>

      <!-- 今天的记录状态角标：未登录不显示（不触碰任何日记业务） -->
      <span v-if="user.isLoggedIn" class="pet-badge" :class="{ pending: !pet.wroteToday }">{{ moodBadge }}</span>

      <!-- key 变化即重建 span，播放一次淡入；图片凭比例自适应，不变形 -->
      <span :key="visualState" class="pet-face">
        <img class="pet-img" :src="IMAGES[visualState]" alt="桌宠" draggable="false" />
      </span>
    </div>
  </template>

  <!-- 一键隐藏后保留一个极小的入口，随时可以喊它回来 -->
  <button v-else class="pet-restore" title="显示桌宠" @click="showPet">
    <AppIcon name="eye" :size="14" /><span>桌宠</span>
  </button>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { usePetStore } from '../stores/pet'
import { useUserStore } from '../stores/user'
import { emotionInfo } from '../utils/constants'
import idleImg from '../assets/pet/idle.png'
import hoverImg from '../assets/pet/hover.png'
import clickImg from '../assets/pet/click.png'
import talkImg from '../assets/pet/talk.png'
import dragImg from '../assets/pet/drag.png'

const router = useRouter()
const pet = usePetStore()
const user = useUserStore()

const IMAGES = { idle: idleImg, hover: hoverImg, click: clickImg, talk: talkImg, drag: dragImg }
const STORAGE_KEY = 'web-pet-position'
const MILESTONES = [3, 7, 14, 30, 60, 100]
// 里程碑按 userId 隔离持久化：同一浏览器换账号也不会串台，且只庆祝一次
const celebrateKey = () => `web-pet-streak-celebrated_${user.userId || 'guest'}`

const ymd = (d = new Date()) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

// ============================================================
// 四套独立台词池：场景互不混用（毕设答辩可直接讲「场景化话术」这块设计）
//   ① DAILY_LINES     日常闲聊：单击气泡 + 8~20 秒自动说话共用
//   ② SAVE_LINES      日记保存后的回应（{emotion} 占位符运行时替换）
//   ③ MILESTONE_LINES 连续打卡祝贺
//   ④ REMINDER_LINES  每日一次的催写提醒
// 接口异常 / 情绪识别失败 → FALLBACK_LINES 兜底，气泡永远不会空白
// ============================================================
const DAILY_LINES = {
  // 未登录专用：只闲聊，不提日记、不提打卡，严格隔离业务逻辑
  guest: [
    '你好呀，我来陪你了',
    '想说话的时候，点我一下就好',
    '在这里等你，随时都可以'
  ],
  pending: [
    '点一下情绪，再补一句话，今天的日记就完成啦',
    '想说的时候，我在这里听',
    '记录不用很长，一句也算数',
    '今天还没记下心情呢，想写的时候点我呀',
    '我在这里等你，慢慢来就好',
    '有空的话，和我说说今天吧'
  ],
  happy: [
    '愿这份美好的心情，能延续一整天 ☀️',
    '看你开心的样子，我也跟着亮起来了',
    '今天的好心情，值得好好收着',
    '愿意的话，把今天的高兴记下来吧',
    '开心的时候，也别忘了照顾自己'
  ],
  calm: [
    '安安静静的一天，也很好',
    '陪你待一会儿，不急',
    '今天的平静，就轻轻记下来吧',
    '这样稳稳地过一天，挺好的'
  ],
  tired: [
    '累了就休息，爱自己是第一优先级',
    '今天辛苦啦，先照顾好自己',
    '不用勉强，慢慢来就可以',
    '累了就歇一会儿，我陪你',
    '把事情放一放，喘口气也没关系'
  ],
  anxious: [
    '焦虑时，请记得：你已经做得很好了 ✨',
    '慢慢呼吸，我在这里陪你',
    '不着急，我们一点点来',
    '心里的结，不必今天就解开',
    '先喝口水，歇一歇再说'
  ],
  low: [
    '慢慢来也没关系，你在努力已经很棒了',
    '今天有点沉也没关系，我陪着你',
    '不用一个人扛着，我在这儿',
    '不用急着好起来，慢慢走就好',
    '你愿意说出来，就已经很勇敢了'
  ],
}
// 保存日记后的回应只在 diary-updated 时取，绝不参与日常随机
const SAVE_LINES = [
  '收到啦，今天是「{emotion}」，我陪你待一会儿',
  '记下啦，这样的一天也算认真过了',
  '收到，我替你把「{emotion}」收好了'
]
const REMINDER_LINES = [
  '今天还没写日记哦，想说的时候点我一下',
  '留一句话给今天吧，哪怕只有一句',
  '我来提醒你啦：今天的心情还没记下呢'
]
// 最后一道防线：任何池为空、取值异常、文案空白，都落到这里
const FALLBACK_LINES = [
  '慢慢来，我在这里陪你',
  '没关系，我一直在',
  '今天也辛苦啦，先照顾好自己'
]
const MILESTONE_LINES = {
  3: '小小的坚持，真可爱',
  7: '谢谢你每天来见我',
  14: '日子被你一点点攒亮了',
  30: '这份温柔的坚持，送给你',
  60: '谢谢你一直带着我',
  100: '我们一起走了好远呀✨',
}
// 情绪编号 → 桌宠心情（字典唯一真源见 utils/constants.js）
const EMO_TO_MOOD = {
  1: 'happy', 7: 'happy', 8: 'happy',   // 开心 / 兴奋 / 满足
  2: 'calm', 9: 'calm',                 // 平静 / 其他
  3: 'tired',                           // 疲惫
  6: 'anxious',                         // 焦虑
  4: 'low', 5: 'low',                   // 难过 / 生气
}
// 非交互时的默认形象：未登录/未写=站立等待；疲惫=漂浮休息；焦虑=指向气泡陪你聊；开心=闭眼笑
const MOOD_IMAGE = {
  guest: 'idle', pending: 'idle', happy: 'talk', calm: 'idle',
  tired: 'drag', anxious: 'click', low: 'idle',
}

const petRef = ref(null)
const x = ref(0)
const y = ref(0)
const state = ref('idle') // idle | hover | click | talk | drag（交互态）
const bubbleText = ref('')
const hovering = ref(false)
const controlsVisible = ref(false)
const menuVisible = ref(false)
const docked = ref('')      // '' | 'left' | 'right'：贴边半隐藏方向
const viewportTick = ref(0) // 窗口缩放时自增，让 displayX 重算
const moodFace = ref(user.isLoggedIn ? 'pending' : 'guest') // 防抖后的心情，只用于换图

// 未登录一律 guest：不读日记、不判情绪、角标也不显示
const mood = computed(() => !user.isLoggedIn
  ? 'guest'
  : (pet.wroteToday ? (EMO_TO_MOOD[Number(pet.todayEmotion)] || 'calm') : 'pending'))
const moodBadge = computed(() =>
  pet.wroteToday ? `今天 · ${emotionInfo(pet.todayEmotion).label}` : '今天 · 待记录')

// 形象防抖：心情稳定 180ms 才换图，情绪短时间内反复变化时不会抽搐
let moodDebounceTimer = null
watch(mood, (v) => {
  clearTimeout(moodDebounceTimer)
  moodDebounceTimer = setTimeout(() => { moodFace.value = v }, 180)
})

// 贴边半隐藏：靠边只露 46px，鼠标移上去自动展开，不强制拉回
const displayX = computed(() => {
  viewportTick.value // 依赖它，resize 后才会重新计算
  if (!docked.value) return x.value
  const w = petRef.value?.offsetWidth || 180
  return docked.value === 'left'
    ? (hovering.value ? 0 : -(w - 46))
    : (hovering.value ? window.innerWidth - w : window.innerWidth - 46)
})

const visualState = computed(() => {
  if (state.value === 'drag') return 'drag'
  if (state.value === 'click') return 'click'
  if (state.value === 'hover') return 'hover'
  if (state.value === 'talk') return 'talk'
  return MOOD_IMAGE[moodFace.value] || 'idle'
})
const currentPool = () => DAILY_LINES[mood.value] || FALLBACK_LINES

let dragging = false
let moved = false
let startX = 0
let startY = 0
let originX = 0
let originY = 0
let bubbleTimer = null
let stateTimer = null
let talkTimer = null
let reminderTimer = null
let singleClickTimer = null
let longPressTimer = null
let longPressed = false
let lastTapAt = 0
let lastLine = ''
let moodInited = false
let chatCooldownUntil = 0 // 保存日记后 30 秒内不自动说话，避免刚回应完又插话

function clamp(px, py) {
  const w = petRef.value?.offsetWidth || 180
  const h = petRef.value?.offsetHeight || 180
  return {
    x: Math.min(Math.max(px, 0), Math.max(0, window.innerWidth - w)),
    y: Math.min(Math.max(py, 0), Math.max(0, window.innerHeight - h))
  }
}

function savePosition() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      x: x.value, y: y.value, docked: docked.value
    }))
  } catch (e) { /* 隐私模式下 localStorage 不可用，忽略 */ }
}

/** 松手时靠近左右边缘就贴边半隐藏，不强制拉回中间 */
function tryDock() {
  const w = petRef.value?.offsetWidth || 180
  if (x.value <= 12) docked.value = 'left'
  else if (x.value + w >= window.innerWidth - 12) docked.value = 'right'
  else docked.value = ''
}

function pickLine(pool) {
  // 池为空 / 接口异常 / 情绪识别失败时落到兜底池，气泡绝不空白
  const list = pool?.length ? pool : FALLBACK_LINES
  let line
  do {
    line = list[Math.floor(Math.random() * list.length)]
  } while (line === lastLine && list.length > 1)
  lastLine = line
  return line
}

/** 统一说话入口：气泡 + 形象 + 结束后自动恢复并排下一次自动说话 */
function say(line, ms = 2800, visual = 'talk') {
  const text = String(line ?? '').trim() || pickLine(FALLBACK_LINES)
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  state.value = visual
  bubbleText.value = text
  bubbleTimer = setTimeout(() => {
    bubbleText.value = ''
    bubbleTimer = null
  }, ms)
  stateTimer = setTimeout(() => {
    stateTimer = null
    restoreState()
    scheduleTalk()
  }, ms)
}

function restoreState() {
  if (pet.hidden) return
  state.value = hovering.value ? 'hover' : 'idle'
}

function scheduleTalk() {
  clearTimeout(talkTimer)
  // 未登录只保留基础交互，不排自动闲聊；闲聊开关关掉也彻底不打扰
  if (!user.isLoggedIn || !pet.chatEnabled) return
  // 刚保存完日记 30 秒内，把下一次说话推到冷却结束之后
  let delay = 8000 + Math.random() * 12000 // 8~20 秒随机
  const rest = chatCooldownUntil - Date.now()
  if (rest > 0) delay = Math.max(delay, rest + 200)
  talkTimer = setTimeout(() => {
    talkTimer = null
    if (pet.hidden || dragging || state.value === 'click' || !user.isLoggedIn || !pet.chatEnabled) {
      scheduleTalk()
      return
    }
    say(pickLine(currentPool()), 2600)
  }, delay)
}

/** 里程碑按用户持久化到 localStorage：每档只庆祝一次，换账号不串台 */
function readCelebrated() {
  try {
    const raw = JSON.parse(localStorage.getItem(celebrateKey()) || '[]')
    return Array.isArray(raw) ? raw : []
  } catch (e) { return [] } // 坏数据当空数组处理
}
function checkMilestone(n) {
  if (!user.isLoggedIn || !n || n <= 0 || dragging) return
  const done = readCelebrated()
  const hit = [...MILESTONES].reverse().find(m => n >= m && !done.includes(m))
  if (!hit) return
  done.push(hit)
  try { localStorage.setItem(celebrateKey(), JSON.stringify(done)) } catch (e) { /* 忽略 */ }
  say(`连续 ${hit} 天啦，${MILESTONE_LINES[hit] || '谢谢你一直来找我'}`, 3800)
}

/** 温和提醒：开启后每天只主动提醒一次，用户关掉就彻底不打扰 */
function maybeRemind() {
  clearTimeout(reminderTimer)
  if (!pet.reminderEnabled || !user.isLoggedIn || pet.wroteToday || pet.hidden) return
  let shown = ''
  try { shown = localStorage.getItem('petReminderShown_' + ymd()) || '' } catch (e) { /* 忽略 */ }
  if (shown === ymd()) return
  reminderTimer = setTimeout(() => {
    reminderTimer = null
    if (!pet.reminderEnabled || pet.wroteToday || pet.hidden || dragging) return
    say(pickLine(REMINDER_LINES), 3600)
    try { localStorage.setItem('petReminderShown_' + ymd(), ymd()) } catch (e) { /* 忽略 */ }
  }, 2500)
}

function onEnter() {
  hovering.value = true
  controlsVisible.value = true
  if (!dragging && !stateTimer) state.value = 'hover'
}

function onLeave() {
  hovering.value = false
  controlsVisible.value = false
  if (!dragging && !stateTimer) state.value = 'idle'
}

function onDown(e) {
  if (e.button !== undefined && e.button !== 0) return
  // 从贴边状态开始拖动：先把它还原到完整位置，避免拖拽瞬间视觉跳变
  if (docked.value) {
    x.value = docked.value === 'left'
      ? 0
      : Math.max(0, window.innerWidth - (petRef.value?.offsetWidth || 180))
    docked.value = ''
  }
  // 点宠物任意处先收起长按菜单（菜单自身的 pointerdown 已 stop，不会走到这里）
  menuVisible.value = false
  longPressed = false
  dragging = true
  moved = false
  startX = e.clientX
  startY = e.clientY
  originX = x.value
  originY = y.value
  state.value = 'drag'
  clearTimeout(bubbleTimer)
  bubbleText.value = ''
  clearTimeout(stateTimer)
  stateTimer = null
  clearTimeout(talkTimer)
  talkTimer = null
  clearTimeout(singleClickTimer)
  singleClickTimer = null
  // 长按 600ms 弹菜单；一旦拖动超过 3px 就在 onMove 里取消
  clearTimeout(longPressTimer)
  longPressTimer = setTimeout(() => {
    longPressTimer = null
    longPressed = true
    menuVisible.value = true
    state.value = hovering.value ? 'hover' : 'idle'
  }, 600)
  e.preventDefault() // 防止选中文字 / 原生拖拽
  window.addEventListener('pointermove', onMove)
  window.addEventListener('pointerup', onUp)
  window.addEventListener('pointercancel', onUp)
}

function onMove(e) {
  if (!dragging) return
  const dx = e.clientX - startX
  const dy = e.clientY - startY
  if (!moved && (Math.abs(dx) > 3 || Math.abs(dy) > 3)) {
    moved = true
    clearTimeout(longPressTimer) // 是拖拽，不是长按
    longPressTimer = null
  }
  const pos = clamp(originX + dx, originY + dy)
  x.value = pos.x
  y.value = pos.y
}

function onUp() {
  if (!dragging) return
  dragging = false
  clearTimeout(longPressTimer)
  longPressTimer = null
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
  window.removeEventListener('pointercancel', onUp)
  if (longPressed) {
    longPressed = false // 长按已弹菜单，这次抬手不算点击
    return
  }
  if (moved) {
    tryDock()      // 先判断是否贴边，再把 x/y/贴边状态一起存下来
    savePosition()
    restoreState()
    scheduleTalk()
  } else {
    handleTap()
  }
}

/** 自己判定双击：onDown 里 preventDefault 会屏蔽浏览器原生 dblclick，不能靠 @dblclick */
function handleTap() {
  const now = Date.now()
  if (now - lastTapAt < 340) {
    lastTapAt = 0
    clearTimeout(singleClickTimer)
    singleClickTimer = null
    clearTimeout(bubbleTimer)
    clearTimeout(stateTimer)
    bubbleText.value = ''
    router.push('/diary/write')
    return
  }
  lastTapAt = now
  clearTimeout(singleClickTimer)
  singleClickTimer = setTimeout(() => {
    singleClickTimer = null
    doClick()
  }, 340)
}

function doClick() {
  // 单击气泡走「日常闲聊」池；未登录时 currentPool() 自动落到 guest 池
  say(pickLine(currentPool()), 2000, 'click')
}

function goWriteFromMenu() {
  menuVisible.value = false
  router.push('/diary/write')
}

function toggleReminder() {
  pet.setReminder(!pet.reminderEnabled)
  if (pet.reminderEnabled) {
    try { localStorage.removeItem('petReminderShown_' + ymd()) } catch (e) { /* 忽略 */ }
    maybeRemind()
  } else {
    clearTimeout(reminderTimer)
    reminderTimer = null
  }
}

function hidePet() {
  pet.setHidden(true)
  controlsVisible.value = false
  menuVisible.value = false
  bubbleText.value = ''
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  bubbleTimer = stateTimer = null
}

function showPet() {
  pet.setHidden(false)
  state.value = 'idle'
  scheduleTalk()
}

function onResize() {
  viewportTick.value++ // 让贴边位置按新的窗口宽度重算
  const pos = clamp(x.value, y.value)
  x.value = pos.x
  y.value = pos.y
}

// 写完日记 / 情绪变化时，桌宠立刻换形象和台词（首次加载不打扰）
watch([() => pet.wroteToday, () => pet.todayEmotion], ([w, e], [ow, oe]) => {
  if (!pet.loaded || !user.isLoggedIn) return
  if (!moodInited) { moodInited = true; return }
  if (w !== ow || e !== oe) {
    if (w && e) {
      // 只在「保存回应」池里取，说完之后进入 30 秒冷却，不打扰用户
      chatCooldownUntil = Date.now() + 30000
      const line = pickLine(SAVE_LINES).replace('{emotion}', emotionInfo(e).label)
      say(line, 3000)
    } else if (!w) say(pickLine(DAILY_LINES.pending), 3000)
  }
})

// 连续打卡达标时触发专属对话
watch(() => pet.streak, (n, o) => { if (n > 0 && n > o) checkMilestone(n) })

// 催写开关变化（与闲聊开关互不干扰）
watch(() => pet.reminderEnabled, (v) => {
  if (v) {
    try { localStorage.removeItem('petReminderShown_' + ymd()) } catch (e) { /* 忽略 */ }
    maybeRemind()
  } else {
    clearTimeout(reminderTimer)
    reminderTimer = null
  }
})

// 闲聊开关变化：关掉立即停排，重新打开马上恢复（跨标签页也走这里）
watch(() => pet.chatEnabled, (v) => {
  if (v) scheduleTalk()
  else { clearTimeout(talkTimer); talkTimer = null }
})

// 登录态变化：立刻切 guest/登录形象，丢弃所有日记相关排程，不残留上一账号状态
watch(() => user.isLoggedIn, (v) => {
  clearTimeout(talkTimer)
  clearTimeout(reminderTimer)
  clearTimeout(moodDebounceTimer)
  talkTimer = reminderTimer = moodDebounceTimer = null
  moodFace.value = v ? 'pending' : 'guest'
  if (v) pet.refresh().then(() => { checkMilestone(pet.streak); maybeRemind() })
  scheduleTalk()
})

onMounted(() => {
  let saved = null
  try { saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null') } catch (e) { /* 坏数据忽略 */ }
  const w = petRef.value?.offsetWidth || 180
  const h = petRef.value?.offsetHeight || 180
  const pos = clamp(
    Number.isFinite(saved?.x) ? saved.x : window.innerWidth - w - 24,
    Number.isFinite(saved?.y) ? saved.y : window.innerHeight - h - 24
  )
  x.value = pos.x
  y.value = pos.y
  // 恢复上次的贴边状态（坏数据直接当没贴边）
  docked.value = saved?.docked === 'left' || saved?.docked === 'right' ? saved.docked : ''
  window.addEventListener('resize', onResize)
  scheduleTalk()
  pet.refresh().then(() => {
    moodInited = true
    checkMilestone(pet.streak)
    maybeRemind()
  })
})

onBeforeUnmount(() => {
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  clearTimeout(talkTimer)
  clearTimeout(reminderTimer)
  clearTimeout(singleClickTimer)
  clearTimeout(longPressTimer)
  clearTimeout(moodDebounceTimer)
  bubbleTimer = stateTimer = talkTimer = reminderTimer = singleClickTimer = longPressTimer = moodDebounceTimer = null
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
  window.removeEventListener('pointercancel', onUp)
  window.removeEventListener('resize', onResize)
})
</script>

<style scoped>
.web-pet {
  position: fixed;
  z-index: 9999;
  width: 180px;
  cursor: grab;
  touch-action: none;
  user-select: none;
  -webkit-user-select: none;
}
.web-pet:active { cursor: grabbing; }

/* 每次换图都会重建这个 span，于是播放一次淡入；晃动/弹跳仍由 img 自己的动画负责 */
.pet-face {
  display: block;
  animation: face-in .2s ease both;
}
@keyframes face-in {
  from { opacity: .12; }
  to   { opacity: 1; }
}

.pet-img {
  display: block;
  width: 100%;
  height: auto;          /* 保持原图比例，不变形 */
  pointer-events: none;
  -webkit-user-drag: none;
  transform-origin: 50% 92%;
  transition: filter 0.3s ease, transform 0.2s ease, opacity 0.2s ease;
}
/* 未写日记：稍微安静一点的色调；已写：恢复原本鲜亮形象 */
.mood-pending .pet-img { filter: saturate(0.72); }

/* 贴边半隐藏：只露 46px，鼠标移上去自动展开，hover 结束再缩回去 */
.web-pet.is-docked .pet-img { opacity: .5; }
.web-pet.is-docked:hover .pet-img { opacity: 1; }
.web-pet.is-docked .pet-badge,
.web-pet.is-docked .pet-tools { opacity: 0; pointer-events: none; }
.web-pet.is-docked:hover .pet-badge,
.web-pet.is-docked:hover .pet-tools { opacity: 1; pointer-events: auto; }
.is-sway .pet-img { animation: pet-sway 1.6s ease-in-out infinite; }
.is-hover .pet-img { transform: scale(1.04); }
.is-click .pet-img { animation: pet-pop 0.35s ease; }
@keyframes pet-sway {
  0%, 100% { transform: rotate(-3deg); }
  50%      { transform: rotate(3deg); }
}
@keyframes pet-pop {
  0%   { transform: scale(1); }
  45%  { transform: scale(1.07); }
  100% { transform: scale(1); }
}

/* CSS 气泡：角色头顶上方，不遮挡脸部 */
.pet-bubble {
  position: absolute;
  left: 50%;
  bottom: calc(100% + 10px);
  transform: translateX(-50%);
  max-width: 260px;
  padding: 8px 14px;
  border-radius: 14px;
  background: #fff;
  color: #5a6b5a;
  font-size: 13px;
  line-height: 1.4;
  white-space: normal;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.14);
  pointer-events: none;
}
.pet-bubble::after {
  content: '';
  position: absolute;
  top: 100%;
  left: 50%;
  transform: translateX(-50%);
  border: 7px solid transparent;
  border-top-color: #fff;
}
.bubble-enter-active,
.bubble-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.bubble-enter-from,
.bubble-leave-to { opacity: 0; transform: translateX(-50%) translateY(6px); }

/* 悬浮时的小开关 */
.pet-tools {
  position: absolute;
  right: -4px;
  bottom: 6px;
  display: flex;
  gap: 4px;
}
.pet-tool {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 1px solid rgba(140, 160, 140, 0.25);
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.94);
  color: #6d866e;
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}
.pet-tool:hover { background: #fff; color: #3c7a48; }

/* 长按弹出的小菜单（触屏主要入口） */
.pet-menu {
  position: absolute;
  right: 0;
  bottom: calc(100% + 8px);
  z-index: 2;
  display: flex;
  flex-direction: column;
  min-width: 156px;
  padding: 5px;
  border: 1px solid rgba(140, 160, 140, 0.22);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.97);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.16);
}
.pet-menu-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: #5a6b5a;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
  white-space: nowrap;
}
.pet-menu-item:hover { background: var(--c-accent-tint, #f2f8f2); color: #3c7a48; }

/* 今天的状态角标：不评判，只陈述 */
.pet-badge {
  position: absolute;
  left: -4px;
  bottom: 8px;
  padding: 3px 8px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.92);
  color: #5a6b5a;
  font-size: 11px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  pointer-events: none;
}
.pet-badge.pending { color: #a58a5c; }

/* 隐藏后保留的小入口 */
.pet-restore {
  position: fixed;
  right: 16px;
  bottom: 16px;
  z-index: 9999;
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 7px 11px;
  border: 1px solid rgba(140, 160, 140, 0.25);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  color: #5a6b5a;
  font-size: 12px;
  cursor: pointer;
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.12);
}
.pet-restore:hover { background: #fff; color: #3c7a48; }
</style>
