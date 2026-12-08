import { useState } from 'react';
import { Pointer, RotateCcw } from 'lucide-react';
import iosHomeImg from '@repo/docs/images/screenshots/ios/ue01-agents-home.png';
import iosDrawerImg from '@repo/docs/images/screenshots/ios/ue01b-sidebar-drawer.png';
import iosSearchImg from '@repo/docs/images/screenshots/ios/ue01c-global-search.png';
import iosChatImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer.png';
import iosModelImg from '@repo/docs/images/screenshots/ios/ue09-model-and-mode.png';
import iosPlanImg from '@repo/docs/images/screenshots/ios/ue11-plan-review.png';
import iosDiffImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review.png';
import iosIslandImg from '@repo/docs/images/screenshots/ios/ue13c-dynamic-island-expanded.png';

import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import androidDrawerImg from '@repo/docs/images/screenshots/android/ue01b-sidebar-drawer.png';
import androidSearchImg from '@repo/docs/images/screenshots/android/ue01c-global-search.png';
import androidChatImg from '@repo/docs/images/screenshots/android/ue07-chat-and-composer.png';
import androidModelImg from '@repo/docs/images/screenshots/android/ue09-model-and-mode.png';
import androidDiffImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review.png';
import androidLiveImg from '@repo/docs/images/screenshots/android/ue13b-live-update-notification.png';

import watchSessionsImg from '@repo/docs/images/screenshots/watch/w01-sessions.png';
import watchDevicesImg from '@repo/docs/images/screenshots/watch/w02-devices.png';
import watchChatImg from '@repo/docs/images/screenshots/watch/w03-chat-stream.png';
import watchChangesImg from '@repo/docs/images/screenshots/watch/w05-changed-files-compact.png';
import watchVoiceImg from '@repo/docs/images/screenshots/watch/w07-voice-input.png';
import watchApprovalImg from '@repo/docs/images/screenshots/watch/w08-approval-notification.png';
import { useI18n } from '../i18n';

interface Hotspot {
  id: string;
  label: string;
  left: string;
  top: string;
  width: string;
  height: string;
  target: string;
  /** Optional dot anchor inside the hotspot; defaults to right edge */
  hideDot?: boolean;
}

interface ScreenNode {
  src: string;
  labelEn: string;
  labelZh: string;
  hotspots: Hotspot[];
}

const IOS_SCREENS: Record<string, ScreenNode> = {
  chat: {
    src: iosChatImg,
    labelEn: 'iOS · Cascade Chat & Approval',
    labelZh: 'iOS · 对话流与审批门控',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '7.5%', width: '13%', height: '5.5%', target: 'home' },
      { id: 'diff', label: 'Changed Files (+128 -14)', left: '63%', top: '7.5%', width: '24%', height: '5.5%', target: 'diff' },
      { id: 'plan', label: 'Implementation Plan', left: '4%', top: '24.5%', width: '92%', height: '7%', target: 'plan' },
      { id: 'allow', label: 'Allow (Live Activity)', left: '50%', top: '62%', width: '44%', height: '5.5%', target: 'island' },
      { id: 'model', label: 'Model & Thinking Effort', left: '16%', top: '89%', width: '40%', height: '5%', target: 'model' },
    ],
  },
  home: {
    src: iosHomeImg,
    labelEn: 'iOS · Agents Home',
    labelZh: 'iOS · 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '2%', top: '8%', width: '13%', height: '5.5%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '85%', top: '8%', width: '13%', height: '5.5%', target: 'search' },
      { id: 'approval', label: 'Needs Approval', left: '4%', top: '64.5%', width: '92%', height: '6%', target: 'chat' },
      { id: 'model', label: 'Model & Thinking Effort', left: '17%', top: '88.5%', width: '38%', height: '5%', target: 'model' },
    ],
  },
  diff: {
    src: iosDiffImg,
    labelEn: 'iOS · Changed Files & Diff',
    labelZh: 'iOS · 变更文件与 Diff',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '7.5%', width: '14%', height: '5.5%', target: 'chat' },
    ],
  },
  plan: {
    src: iosPlanImg,
    labelEn: 'iOS · Implementation Plan',
    labelZh: 'iOS · 实施计划评审',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '7.5%', width: '14%', height: '5.5%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '89%', width: '92%', height: '6.5%', target: 'chat' },
    ],
  },
  island: {
    src: iosIslandImg,
    labelEn: 'iOS · Dynamic Island Live',
    labelZh: 'iOS · 灵动岛实时活动',
    hotspots: [
      { id: 'return', label: 'Return to Chat', left: '4%', top: '3%', width: '92%', height: '24%', target: 'chat' },
      { id: 'bg', label: 'Return to Chat', left: '0%', top: '28%', width: '100%', height: '72%', target: 'chat', hideDot: true },
    ],
  },
  drawer: {
    src: iosDrawerImg,
    labelEn: 'iOS · Sidebar Drawer',
    labelZh: 'iOS · 侧边会话抽屉',
    hotspots: [
      { id: 'close', label: 'Back to Home', left: '78%', top: '0%', width: '22%', height: '100%', target: 'home' },
      { id: 'session', label: 'Open Session', left: '4%', top: '22%', width: '72%', height: '30%', target: 'chat' },
    ],
  },
  search: {
    src: iosSearchImg,
    labelEn: 'iOS · Global Search',
    labelZh: 'iOS · 全局搜索',
    hotspots: [
      { id: 'close', label: 'Back to Home', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home' },
      { id: 'result', label: 'Open Match', left: '4%', top: '26%', width: '92%', height: '26%', target: 'chat' },
    ],
  },
  model: {
    src: iosModelImg,
    labelEn: 'iOS · Model & Effort',
    labelZh: 'iOS · 模型与思考深度',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat' },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', hideDot: true },
    ],
  },
};

const ANDROID_SCREENS: Record<string, ScreenNode> = {
  home: {
    src: androidHomeImg,
    labelEn: 'Android · Material 3 Home',
    labelZh: 'Android · Material 3 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '4%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '84%', top: '6.5%', width: '12%', height: '5.5%', target: 'search' },
      { id: 'approval', label: 'Needs Approval', left: '4%', top: '71.5%', width: '92%', height: '6%', target: 'chat' },
      { id: 'model', label: 'Model & Effort', left: '17%', top: '89%', width: '43%', height: '5.5%', target: 'model' },
    ],
  },
  chat: {
    src: androidChatImg,
    labelEn: 'Android · Cascade Chat',
    labelZh: 'Android · 对话流与审批',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '6.5%', width: '13%', height: '5.5%', target: 'home' },
      { id: 'diff', label: 'Changed Files', left: '62%', top: '6.5%', width: '24%', height: '5.5%', target: 'diff' },
      { id: 'allow', label: 'Approve (Live Update)', left: '50%', top: '60%', width: '45%', height: '6%', target: 'live' },
      { id: 'model', label: 'Model & Effort', left: '16%', top: '89%', width: '42%', height: '5.5%', target: 'model' },
    ],
  },
  diff: {
    src: androidDiffImg,
    labelEn: 'Android · Changed Files & Diff',
    labelZh: 'Android · 变更文件与 Diff',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '6.5%', width: '14%', height: '5.5%', target: 'chat' },
    ],
  },
  live: {
    src: androidLiveImg,
    labelEn: 'Android · Live Update Notification',
    labelZh: 'Android · 实时进度通知',
    hotspots: [
      { id: 'open', label: 'Open Chat', left: '4%', top: '12%', width: '92%', height: '32%', target: 'chat' },
      { id: 'bg', label: 'Back to Home', left: '0%', top: '45%', width: '100%', height: '55%', target: 'home', hideDot: true },
    ],
  },
  drawer: {
    src: androidDrawerImg,
    labelEn: 'Android · Sidebar Drawer',
    labelZh: 'Android · 侧边会话抽屉',
    hotspots: [
      { id: 'close', label: 'Back to Home', left: '78%', top: '0%', width: '22%', height: '100%', target: 'home' },
      { id: 'session', label: 'Open Session', left: '4%', top: '22%', width: '72%', height: '30%', target: 'chat' },
    ],
  },
  search: {
    src: androidSearchImg,
    labelEn: 'Android · Global Search',
    labelZh: 'Android · 全局搜索',
    hotspots: [
      { id: 'close', label: 'Back to Home', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home' },
      { id: 'result', label: 'Open Match', left: '4%', top: '26%', width: '92%', height: '26%', target: 'chat' },
    ],
  },
  model: {
    src: androidModelImg,
    labelEn: 'Android · Model & Effort',
    labelZh: 'Android · 模型与思考深度',
    hotspots: [
      { id: 'dismiss', label: 'Back to Home', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home' },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'home', hideDot: true },
    ],
  },
};

const WATCH_SCREENS: Record<string, ScreenNode> = {
  approval: {
    src: watchApprovalImg,
    labelEn: 'Apple Watch · Wrist Approval',
    labelZh: 'Apple Watch · 抬手审批',
    hotspots: [
      { id: 'details', label: 'Show Details', left: '8%', top: '55%', width: '58%', height: '12%', target: 'changes' },
      { id: 'allow', label: 'Allow', left: '6%', top: '71%', width: '88%', height: '14%', target: 'sessions' },
      { id: 'deny', label: 'Deny', left: '6%', top: '86%', width: '88%', height: '13%', target: 'sessions', hideDot: true },
    ],
  },
  sessions: {
    src: watchSessionsImg,
    labelEn: 'Apple Watch · Active Sessions',
    labelZh: 'Apple Watch · 活跃会话',
    hotspots: [
      { id: 'devices', label: 'Online Devices', left: '4%', top: '14%', width: '22%', height: '16%', target: 'devices' },
      { id: 'voice', label: 'Voice Task', left: '76%', top: '14%', width: '20%', height: '16%', target: 'voice' },
      { id: 'approval', label: 'Rate Limiter (Approve)', left: '4%', top: '39%', width: '92%', height: '20%', target: 'approval' },
      { id: 'chat', label: 'Chat Stream', left: '4%', top: '60%', width: '92%', height: '19%', target: 'chat' },
    ],
  },
  changes: {
    src: watchChangesImg,
    labelEn: 'Apple Watch · Changed Files',
    labelZh: 'Apple Watch · 变更文件',
    hotspots: [
      { id: 'back', label: 'Back to Approval', left: '0%', top: '0%', width: '100%', height: '100%', target: 'approval' },
    ],
  },
  devices: {
    src: watchDevicesImg,
    labelEn: 'Apple Watch · Online Devices',
    labelZh: 'Apple Watch · 在线主机',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions' },
    ],
  },
  voice: {
    src: watchVoiceImg,
    labelEn: 'Apple Watch · Voice Input',
    labelZh: 'Apple Watch · 语音派发任务',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions' },
    ],
  },
  chat: {
    src: watchChatImg,
    labelEn: 'Apple Watch · Chat Stream',
    labelZh: 'Apple Watch · 对话进度',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions' },
    ],
  },
};

function InteractiveScreen({
  screen,
  onSelect,
  frameClass,
  imgClass,
}: {
  screen: ScreenNode;
  onSelect: (target: string) => void;
  frameClass: string;
  imgClass: string;
}) {
  return (
    <div className={frameClass}>
      <div className="relative overflow-hidden rounded-[inherit]">
        <img
          src={screen.src}
          alt={screen.labelEn}
          className={`block select-none ${imgClass}`}
          draggable={false}
        />
        {screen.hotspots.map((spot) => (
          <button
            key={spot.id}
            type="button"
            title={spot.label}
            aria-label={spot.label}
            onClick={() => onSelect(spot.target)}
            style={{
              left: spot.left,
              top: spot.top,
              width: spot.width,
              height: spot.height,
            }}
            className="group absolute cursor-pointer rounded-lg transition-colors hover:bg-blue-400/15 hover:ring-1 hover:ring-blue-400/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-400"
          >
            {!spot.hideDot && (
              <span className="pointer-events-none absolute right-1 top-1 flex h-2.5 w-2.5">
                <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-blue-400 opacity-60" />
                <span className="relative inline-flex h-2.5 w-2.5 rounded-full border border-obsidian-900 bg-blue-400" />
              </span>
            )}
          </button>
        ))}
      </div>
    </div>
  );
}

export function InteractiveDeviceShowcase() {
  const { locale } = useI18n();
  const isZh = locale === 'zh-CN';

  const [iosKey, setIosKey] = useState('chat');
  const [androidKey, setAndroidKey] = useState('home');
  const [watchKey, setWatchKey] = useState('approval');

  const isModified = iosKey !== 'chat' || androidKey !== 'home' || watchKey !== 'approval';

  const resetAll = () => {
    setIosKey('chat');
    setAndroidKey('home');
    setWatchKey('approval');
  };

  const iosScreen = IOS_SCREENS[iosKey] ?? IOS_SCREENS.chat;
  const androidScreen = ANDROID_SCREENS[androidKey] ?? ANDROID_SCREENS.home;
  const watchScreen = WATCH_SCREENS[watchKey] ?? WATCH_SCREENS.approval;

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Interactive Hint Bar */}
      <div className="mb-6 flex flex-wrap items-center justify-center gap-3">
        <span className="inline-flex items-center gap-2 rounded-full border border-obsidian-700 bg-obsidian-850 px-3.5 py-1.5 text-xs text-slate-300">
          <Pointer className="h-3.5 w-3.5 text-blue-400" />
          <span>
            {isZh
              ? '可直接点击设备里的蓝色热区，体验真实 App 交互'
              : 'Tap the blue hotspots inside each device to try real app flows'}
          </span>
        </span>
        {isModified && (
          <button
            type="button"
            onClick={resetAll}
            className="inline-flex items-center gap-1.5 rounded-full border border-obsidian-700 bg-obsidian-850 px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-slate-500 hover:text-white"
          >
            <RotateCcw className="h-3 w-3" />
            <span>{isZh ? '重置视图' : 'Reset'}</span>
          </button>
        )}
      </div>

      {/* Tightly Spaced 3-Device Trio */}
      <div className="flex flex-wrap items-end justify-center gap-5 md:flex-nowrap lg:gap-7">
        {/* iOS */}
        <figure className="flex flex-col items-center">
          <InteractiveScreen
            screen={iosScreen}
            onSelect={setIosKey}
            frameClass="overflow-hidden rounded-[2rem] border-2 border-obsidian-700 bg-black p-1.5 shadow-2xl shadow-black/60"
            imgClass="w-[230px] rounded-[1.6rem] sm:w-[242px]"
          />
          <figcaption className="mt-3 text-xs font-medium text-slate-400">
            {isZh ? iosScreen.labelZh : iosScreen.labelEn}
          </figcaption>
        </figure>

        {/* Android */}
        <figure className="flex flex-col items-center">
          <InteractiveScreen
            screen={androidScreen}
            onSelect={setAndroidKey}
            frameClass="overflow-hidden rounded-[2rem] border-2 border-blue-500/30 bg-black p-1.5 shadow-2xl shadow-blue-950/30"
            imgClass="w-[230px] rounded-[1.6rem] sm:w-[242px]"
          />
          <figcaption className="mt-3 text-xs font-medium text-slate-400">
            {isZh ? androidScreen.labelZh : androidScreen.labelEn}
          </figcaption>
        </figure>

        {/* Apple Watch */}
        <figure className="flex flex-col items-center">
          <InteractiveScreen
            screen={watchScreen}
            onSelect={setWatchKey}
            frameClass="overflow-hidden rounded-[2.25rem] border-2 border-obsidian-700 bg-black p-2 shadow-2xl shadow-black/60"
            imgClass="w-[180px] rounded-[1.75rem] sm:w-[192px]"
          />
          <figcaption className="mt-3 text-xs font-medium text-slate-400">
            {isZh ? watchScreen.labelZh : watchScreen.labelEn}
          </figcaption>
        </figure>
      </div>
    </section>
  );
}
