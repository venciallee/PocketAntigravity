import { useState } from 'react';
import { Check, Eye, Moon, Pointer, RotateCcw, Sun, XCircle } from 'lucide-react';

import iosHomeImg from '@repo/docs/images/screenshots/ios/ue01-agents-home.png';
import iosHomeLightImg from '@repo/docs/images/screenshots/ios/ue01-agents-home-light.png';
import iosDrawerImg from '@repo/docs/images/screenshots/ios/ue01b-sidebar-drawer.png';
import iosSearchImg from '@repo/docs/images/screenshots/ios/ue01c-global-search.png';
import iosAutomationsImg from '@repo/docs/images/screenshots/ios/ue06-automations.png';
import iosChatImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer.png';
import iosChatLightImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer-light.png';
import iosPermissionsImg from '@repo/docs/images/screenshots/ios/ue07b-permissions-preset.png';
import iosOverviewImg from '@repo/docs/images/screenshots/ios/ue07c-conversation-overview.png';
import iosAddContextImg from '@repo/docs/images/screenshots/ios/ue08-add-context.png';
import iosModelImg from '@repo/docs/images/screenshots/ios/ue09-model-and-mode.png';
import iosPlanImg from '@repo/docs/images/screenshots/ios/ue11-plan-review.png';
import iosDiffImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review.png';
import iosDiffLightImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review-light.png';
import iosSettingsImg from '@repo/docs/images/screenshots/ios/ue15-settings.png';
import iosSettingsLightImg from '@repo/docs/images/screenshots/ios/ue15-settings-light.png';

import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import androidHomeLightImg from '@repo/docs/images/screenshots/android/ue01-agents-home-light.png';
import androidDrawerImg from '@repo/docs/images/screenshots/android/ue01b-sidebar-drawer.png';
import androidSearchImg from '@repo/docs/images/screenshots/android/ue01c-global-search.png';
import androidAutomationsImg from '@repo/docs/images/screenshots/android/ue06-automations.png';
import androidChatImg from '@repo/docs/images/screenshots/android/ue07-chat-and-composer.png';
import androidChatLightImg from '@repo/docs/images/screenshots/android/ue07-chat-and-composer-light.png';
import androidPermissionsImg from '@repo/docs/images/screenshots/android/ue07b-permissions-preset.png';
import androidAddContextImg from '@repo/docs/images/screenshots/android/ue08-add-context.png';
import androidModelImg from '@repo/docs/images/screenshots/android/ue09-model-and-mode.png';
import androidPlanImg from '@repo/docs/images/screenshots/android/ue11-plan-review.png';
import androidDiffImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review.png';
import androidDiffLightImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review-light.png';
import androidSettingsImg from '@repo/docs/images/screenshots/android/ue15-settings.png';
import androidSettingsLightImg from '@repo/docs/images/screenshots/android/ue15-settings-light.png';

import watchSessionsImg from '@repo/docs/images/screenshots/watch/w01-sessions.png';
import watchDevicesImg from '@repo/docs/images/screenshots/watch/w02-devices.png';
import watchChatImg from '@repo/docs/images/screenshots/watch/w03-chat-stream.png';
import watchChangesImg from '@repo/docs/images/screenshots/watch/w05-changed-files-compact.png';
import watchVoiceImg from '@repo/docs/images/screenshots/watch/w07-voice-input.png';
import watchApprovalImg from '@repo/docs/images/screenshots/watch/w08-approval-notification.png';
import { useI18n } from '../i18n';
import { useTheme } from '../theme';

type PlatformId = 'ios' | 'android' | 'watch';
type SlotIndex = 0 | 1 | 2;

interface Hotspot {
  id: string;
  label: string;
  left: string;
  top: string;
  width: string;
  height: string;
  target?: string;
  action?: 'approve' | 'deny';
  subtle?: boolean;
}

interface ScreenNode {
  src: string;
  lightSrc?: string;
  labelEn: string;
  labelZh: string;
  hotspots: Hotspot[];
}

interface SlotMeta {
  defaultScreen: string;
  tabEn: string;
  tabZh: string;
}

const PLATFORM_SLOTS: Record<PlatformId, [SlotMeta, SlotMeta, SlotMeta]> = {
  ios: [
    { defaultScreen: 'drawer', tabEn: 'Sidebar', tabZh: '抽屉' },
    { defaultScreen: 'home', tabEn: 'Home', tabZh: '首页' },
    { defaultScreen: 'chat', tabEn: 'Chat', tabZh: '会话页' },
  ],
  android: [
    { defaultScreen: 'drawer', tabEn: 'Sidebar', tabZh: '抽屉' },
    { defaultScreen: 'home', tabEn: 'Home', tabZh: '首页' },
    { defaultScreen: 'chat', tabEn: 'Chat', tabZh: '会话页' },
  ],
  watch: [
    { defaultScreen: 'sessions', tabEn: 'Sessions', tabZh: '会话列表' },
    { defaultScreen: 'approval', tabEn: 'Approval', tabZh: '手表审批' },
    { defaultScreen: 'chat', tabEn: 'Progress', tabZh: '运行进度' },
  ],
};

const IOS_SCREENS: Record<string, ScreenNode> = {
  chat: {
    src: iosChatImg,
    lightSrc: iosChatLightImg,
    labelEn: 'iOS · Chat & Approval',
    labelZh: 'iOS · 会话与审批',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '15%', height: '7%', target: 'home' },
      { id: 'diff', label: 'Code Changes (+128 -14)', left: '61%', top: '6.5%', width: '25%', height: '7%', target: 'diff' },
      { id: 'overview', label: 'Overview', left: '86%', top: '6.5%', width: '12%', height: '7%', target: 'overview' },
      { id: 'plan', label: 'Plan Review', left: '4%', top: '24%', width: '92%', height: '8%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '5%', top: '61.5%', width: '44%', height: '7%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '51%', top: '61.5%', width: '44%', height: '7%', action: 'approve' },
      { id: 'add-context', label: 'Add Files', left: '4%', top: '88%', width: '13%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Choose Model', left: '17%', top: '88%', width: '42%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Approval Mode', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  home: {
    src: iosHomeImg,
    lightSrc: iosHomeLightImg,
    labelEn: 'iOS · Home',
    labelZh: 'iOS · 首页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2%', top: '7%', width: '15%', height: '7%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '83%', top: '7%', width: '15%', height: '7%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '64%', width: '92%', height: '7%', target: 'chat' },
      { id: 'add-context', label: 'Add Files', left: '4%', top: '88%', width: '13%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Choose Model', left: '18%', top: '88%', width: '40%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Approval Mode', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  drawer: {
    src: iosDrawerImg,
    labelEn: 'iOS · Sidebar',
    labelZh: 'iOS · 抽屉',
    hotspots: [
      { id: 'close-icon', label: 'Close Sidebar', left: '2%', top: '7%', width: '15%', height: '6.5%', target: 'home' },
      { id: 'search', label: 'Search', left: '67%', top: '7%', width: '15%', height: '6.5%', target: 'search' },
      { id: 'automations', label: 'Automations', left: '3%', top: '20%', width: '76%', height: '6%', target: 'automations' },
      { id: 'session', label: 'Open Conversation', left: '3%', top: '54.5%', width: '76%', height: '6.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '89%', width: '76%', height: '7%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  overview: {
    src: iosOverviewImg,
    labelEn: 'iOS · Overview',
    labelZh: 'iOS · 对话概览',
    hotspots: [
      { id: 'done', label: 'Done', left: '74%', top: '6.5%', width: '23%', height: '7%', target: 'chat' },
      { id: 'diff', label: 'View All Code Changes', left: '6%', top: '37.5%', width: '88%', height: '7.5%', target: 'diff' },
      { id: 'plan', label: 'Plan Review', left: '6%', top: '52%', width: '88%', height: '8.5%', target: 'plan' },
    ],
  },
  diff: {
    src: iosDiffImg,
    lightSrc: iosDiffLightImg,
    labelEn: 'iOS · Code Changes',
    labelZh: 'iOS · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'chat' },
    ],
  },
  plan: {
    src: iosPlanImg,
    labelEn: 'iOS · Plan Review',
    labelZh: 'iOS · 计划确认',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '88%', width: '92%', height: '8%', target: 'chat' },
    ],
  },
  automations: {
    src: iosAutomationsImg,
    labelEn: 'iOS · Automations',
    labelZh: 'iOS · 定时任务',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'drawer' },
    ],
  },
  settings: {
    src: iosSettingsImg,
    lightSrc: iosSettingsLightImg,
    labelEn: 'iOS · Settings',
    labelZh: 'iOS · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'drawer' },
    ],
  },
  search: {
    src: iosSearchImg,
    labelEn: 'iOS · Search',
    labelZh: 'iOS · 搜索',
    hotspots: [
      { id: 'close', label: 'Close Search', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home', subtle: true },
      { id: 'result', label: 'Open Session', left: '4%', top: '24%', width: '92%', height: '30%', target: 'chat' },
    ],
  },
  addContext: {
    src: iosAddContextImg,
    labelEn: 'iOS · Add Files',
    labelZh: 'iOS · 添加文件',
    hotspots: [
      { id: 'dismiss', label: 'Close Menu', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Item', left: '4%', top: '44%', width: '70%', height: '34%', target: 'chat' },
    ],
  },
  model: {
    src: iosModelImg,
    labelEn: 'iOS · Choose Model',
    labelZh: 'iOS · 选择模型',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
  permissions: {
    src: iosPermissionsImg,
    labelEn: 'iOS · Approval Mode',
    labelZh: 'iOS · 审批模式',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Mode', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
};

const ANDROID_SCREENS: Record<string, ScreenNode> = {
  home: {
    src: androidHomeImg,
    lightSrc: androidHomeLightImg,
    labelEn: 'Android · Home',
    labelZh: 'Android · 首页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar', left: '2%', top: '5.5%', width: '16%', height: '7%', target: 'drawer' },
      { id: 'search', label: 'Search', left: '82%', top: '5.5%', width: '16%', height: '7%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '71%', width: '92%', height: '7%', target: 'chat' },
      { id: 'add-context', label: 'Add Files', left: '4%', top: '88%', width: '14%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Choose Model', left: '18%', top: '88%', width: '42%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Approval Mode', left: '61%', top: '88%', width: '13%', height: '7%', target: 'permissions' },
    ],
  },
  chat: {
    src: androidChatImg,
    lightSrc: androidChatLightImg,
    labelEn: 'Android · Chat & Approval',
    labelZh: 'Android · 会话与审批',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '16%', height: '7%', target: 'home' },
      { id: 'diff', label: 'Code Changes', left: '60%', top: '5.5%', width: '26%', height: '7%', target: 'diff' },
      { id: 'plan', label: 'Plan Review', left: '4%', top: '24%', width: '92%', height: '7.5%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '5%', top: '59.5%', width: '44%', height: '7%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '51%', top: '59.5%', width: '44%', height: '7%', action: 'approve' },
      { id: 'model', label: 'Choose Model', left: '16%', top: '88%', width: '43%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Approval Mode', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  drawer: {
    src: androidDrawerImg,
    labelEn: 'Android · Sidebar',
    labelZh: 'Android · 抽屉',
    hotspots: [
      { id: 'automations', label: 'Automations', left: '3%', top: '19.5%', width: '76%', height: '6%', target: 'automations' },
      { id: 'session', label: 'Open Conversation', left: '3%', top: '52.5%', width: '76%', height: '6.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '88%', width: '76%', height: '7.5%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  diff: {
    src: androidDiffImg,
    lightSrc: androidDiffLightImg,
    labelEn: 'Android · Code Changes',
    labelZh: 'Android · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'chat' },
    ],
  },
  plan: {
    src: androidPlanImg,
    labelEn: 'Android · Plan Review',
    labelZh: 'Android · 计划确认',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '88%', width: '92%', height: '8%', target: 'chat' },
    ],
  },
  automations: {
    src: androidAutomationsImg,
    labelEn: 'Android · Automations',
    labelZh: 'Android · 定时任务',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'drawer' },
    ],
  },
  settings: {
    src: androidSettingsImg,
    lightSrc: androidSettingsLightImg,
    labelEn: 'Android · Settings',
    labelZh: 'Android · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Sidebar', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'drawer' },
    ],
  },
  search: {
    src: androidSearchImg,
    labelEn: 'Android · Search',
    labelZh: 'Android · 搜索',
    hotspots: [
      { id: 'close', label: 'Close Search', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home', subtle: true },
      { id: 'result', label: 'Open Session', left: '4%', top: '24%', width: '92%', height: '30%', target: 'chat' },
    ],
  },
  addContext: {
    src: androidAddContextImg,
    labelEn: 'Android · Add Files',
    labelZh: 'Android · 添加文件',
    hotspots: [
      { id: 'dismiss', label: 'Close Menu', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Item', left: '4%', top: '44%', width: '70%', height: '34%', target: 'home' },
    ],
  },
  model: {
    src: androidModelImg,
    labelEn: 'Android · Choose Model',
    labelZh: 'Android · 选择模型',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'home', subtle: true },
    ],
  },
  permissions: {
    src: androidPermissionsImg,
    labelEn: 'Android · Approval Mode',
    labelZh: 'Android · 审批模式',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Mode', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
};

const WATCH_SCREENS: Record<string, ScreenNode> = {
  approval: {
    src: watchApprovalImg,
    labelEn: 'Apple Watch · Approval',
    labelZh: 'Apple Watch · 手表审批',
    hotspots: [
      { id: 'details', label: 'Show Details → Code Changes', left: '6%', top: '54%', width: '62%', height: '14%', target: 'changes' },
      { id: 'allow', label: 'Allow → Sessions', left: '5%', top: '70%', width: '90%', height: '15%', target: 'sessions' },
      { id: 'deny', label: 'Deny → Sessions', left: '5%', top: '86%', width: '90%', height: '13%', target: 'sessions' },
    ],
  },
  sessions: {
    src: watchSessionsImg,
    labelEn: 'Apple Watch · Sessions',
    labelZh: 'Apple Watch · 会话列表',
    hotspots: [
      { id: 'devices', label: 'Connected Computers', left: '3%', top: '13%', width: '25%', height: '18%', target: 'devices' },
      { id: 'voice', label: 'Voice Input', left: '74%', top: '13%', width: '24%', height: '18%', target: 'voice' },
      { id: 'approval', label: 'Rate Limiter → Approve', left: '4%', top: '39%', width: '92%', height: '20%', target: 'approval' },
      { id: 'chat', label: 'Progress', left: '4%', top: '60%', width: '92%', height: '19%', target: 'chat' },
    ],
  },
  changes: {
    src: watchChangesImg,
    labelEn: 'Apple Watch · Code Changes',
    labelZh: 'Apple Watch · 代码改动',
    hotspots: [
      { id: 'back', label: 'Back to Approval', left: '0%', top: '0%', width: '100%', height: '100%', target: 'approval', subtle: true },
    ],
  },
  devices: {
    src: watchDevicesImg,
    labelEn: 'Apple Watch · Computers',
    labelZh: 'Apple Watch · 已连电脑',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
  voice: {
    src: watchVoiceImg,
    labelEn: 'Apple Watch · Voice Input',
    labelZh: 'Apple Watch · 语音输入',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
  chat: {
    src: watchChatImg,
    labelEn: 'Apple Watch · Progress',
    labelZh: 'Apple Watch · 运行进度',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
};

const PLATFORM_SCREENS: Record<PlatformId, Record<string, ScreenNode>> = {
  ios: IOS_SCREENS,
  android: ANDROID_SCREENS,
  watch: WATCH_SCREENS,
};

function InteractiveScreen({
  screen,
  preferLightScreen,
  onNavigate,
  onDecision,
  decision,
  onClearDecision,
  showHotspots,
  isZh,
  frameClass,
  imgClass,
}: {
  screen: ScreenNode;
  preferLightScreen: boolean;
  onNavigate: (target: string) => void;
  onDecision?: (decision: 'approve' | 'deny') => void;
  decision?: 'approve' | 'deny' | null;
  onClearDecision?: () => void;
  showHotspots: boolean;
  isZh: boolean;
  frameClass: string;
  imgClass: string;
}) {
  const activeSrc = preferLightScreen && screen.lightSrc ? screen.lightSrc : screen.src;

  return (
    <div className={`group/device ${frameClass}`}>
      <div className="relative overflow-hidden rounded-[inherit]">
        <img
          src={activeSrc}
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
            onClick={() => {
              if (spot.action && onDecision) {
                onDecision(spot.action);
              } else if (spot.target) {
                onNavigate(spot.target);
              }
            }}
            style={{
              left: spot.left,
              top: spot.top,
              width: spot.width,
              height: spot.height,
              WebkitTapHighlightColor: 'transparent',
            }}
            className={`absolute cursor-pointer touch-manipulation rounded-lg transition-all active:bg-[#8EB4FF]/30 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8EB4FF] ${
              spot.subtle
                ? 'hover:bg-white/5'
                : showHotspots
                  ? 'bg-[#8EB4FF]/15 ring-1 ring-[#8EB4FF]/70 hover:bg-[#8EB4FF]/25'
                  : 'group-hover/device:ring-1 group-hover/device:ring-[#8EB4FF]/35 hover:bg-[#8EB4FF]/15 hover:!ring-[#8EB4FF]/85'
            }`}
          />
        ))}

        {/* In-page approval feedback overlay */}
        {decision && (
          <button
            type="button"
            onClick={onClearDecision}
            style={{ left: '5%', top: '61%', width: '90%' }}
            className={`absolute flex touch-manipulation items-center justify-center gap-1.5 rounded-xl border px-3 py-2 text-[11px] font-semibold shadow-lg backdrop-blur-md transition-opacity hover:opacity-90 ${
              decision === 'approve'
                ? 'border-emerald-400/40 bg-emerald-950/95 text-emerald-200'
                : 'border-amber-400/40 bg-amber-950/95 text-amber-200'
            }`}
          >
            {decision === 'approve' ? (
              <>
                <Check className="h-3.5 w-3.5 text-emerald-400" />
                <span>{isZh ? '已批准 · 继续执行 Step 5' : 'Approved · Running step 5'}</span>
              </>
            ) : (
              <>
                <XCircle className="h-3.5 w-3.5 text-amber-400" />
                <span>{isZh ? '已拒绝 · 跳过此命令' : 'Denied · Command skipped'}</span>
              </>
            )}
          </button>
        )}
      </div>
    </div>
  );
}

function AppleWatchHardwareFrame({
  screen,
  onNavigate,
  showHotspots,
  isZh,
  isDarkTheme,
}: {
  screen: ScreenNode;
  onNavigate: (target: string) => void;
  showHotspots: boolean;
  isZh: boolean;
  isDarkTheme: boolean;
}) {
  const watchShadowClass = isDarkTheme
    ? 'shadow-[0_24px_60px_-12px_rgba(0,0,0,0.85)]'
    : 'shadow-[0_22px_50px_-12px_rgba(11,14,23,0.32)]';

  return (
    <div className="relative flex flex-col items-center py-1">
      <div
        aria-hidden="true"
        className="-mb-2 h-12 w-[106px] rounded-t-[1.35rem] border-x border-t border-white/[0.08] bg-gradient-to-b from-[#0E121B] via-[#151B27] to-[#1B2231] shadow-inner md:h-14 md:w-[104px]"
      />
      <div className="relative z-10">
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[5px] top-[23%] h-8 w-[5px] rounded-r-[3px] border-y border-r border-white/20 bg-gradient-to-b from-slate-500 via-slate-700 to-slate-600 shadow"
        />
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[3.5px] top-[52%] h-11 w-[3px] rounded-r-[2px] border-y border-r border-white/15 bg-slate-700/90"
        />
        <InteractiveScreen
          screen={screen}
          preferLightScreen={false}
          onNavigate={onNavigate}
          showHotspots={showHotspots}
          isZh={isZh}
          frameClass={`overflow-hidden rounded-[2.45rem] border border-white/[0.16] bg-[#06080D] p-2.5 ring-1 ring-inset ring-white/[0.05] ${watchShadowClass}`}
          imgClass="w-[206px] rounded-[1.85rem] md:w-[184px] md:rounded-[1.7rem]"
        />
      </div>
      <div
        aria-hidden="true"
        className="-mt-2 h-12 w-[106px] rounded-b-[1.35rem] border-x border-b border-white/[0.08] bg-gradient-to-t from-[#0E121B] via-[#151B27] to-[#1B2231] shadow-inner md:h-14 md:w-[104px]"
      />
    </div>
  );
}

export function InteractiveDeviceShowcase() {
  const { locale } = useI18n();
  const { theme, toggleTheme } = useTheme();
  const isZh = locale === 'zh-CN';
  const isDarkTheme = theme === 'dark';
  const preferLightScreen = theme === 'light';

  // Unified platform tabs across Desktop & Mobile (defaults to iOS)
  const [platform, setPlatform] = useState<PlatformId>('ios');
  const [mobileSlot, setMobileSlot] = useState<SlotIndex>(1);
  const [showHotspots, setShowHotspots] = useState(false);

  // Independent interactive screen state for each of the 3 slots on each platform
  const [slotScreens, setSlotScreens] = useState<Record<PlatformId, [string, string, string]>>({
    ios: ['drawer', 'home', 'chat'],
    android: ['drawer', 'home', 'chat'],
    watch: ['sessions', 'approval', 'chat'],
  });

  const [slotDecisions, setSlotDecisions] = useState<
    Record<PlatformId, ['approve' | 'deny' | null, 'approve' | 'deny' | null, 'approve' | 'deny' | null]>
  >({
    ios: [null, null, null],
    android: [null, null, null],
    watch: [null, null, null],
  });

  const activeSlots = PLATFORM_SLOTS[platform];
  const activeScreenKeys = slotScreens[platform];
  const activeDecisions = slotDecisions[platform];
  const screenMap = PLATFORM_SCREENS[platform];

  const isModified = activeSlots.some(
    (slot, idx) =>
      activeScreenKeys[idx] !== slot.defaultScreen || activeDecisions[idx] !== null,
  );

  const handleSlotNavigate = (slotIdx: SlotIndex, target: string) => {
    setSlotScreens((prev) => {
      const nextTuple = [...prev[platform]] as [string, string, string];
      nextTuple[slotIdx] = target;
      return { ...prev, [platform]: nextTuple };
    });
    setSlotDecisions((prev) => {
      const nextTuple = [...prev[platform]] as [
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
      ];
      nextTuple[slotIdx] = null;
      return { ...prev, [platform]: nextTuple };
    });
  };

  const handleSlotDecision = (slotIdx: SlotIndex, decision: 'approve' | 'deny' | null) => {
    setSlotDecisions((prev) => {
      const nextTuple = [...prev[platform]] as [
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
        'approve' | 'deny' | null,
      ];
      nextTuple[slotIdx] = decision;
      return { ...prev, [platform]: nextTuple };
    });
  };

  const resetCurrentPlatform = () => {
    setSlotScreens((prev) => ({
      ...prev,
      [platform]: [
        activeSlots[0].defaultScreen,
        activeSlots[1].defaultScreen,
        activeSlots[2].defaultScreen,
      ],
    }));
    setSlotDecisions((prev) => ({
      ...prev,
      [platform]: [null, null, null],
    }));
  };

  const phoneFrameBase =
    'overflow-hidden rounded-[2.25rem] border p-1.5 ring-1 ring-inset ring-white/[0.10]';
  const phoneFrameClass = isDarkTheme
    ? `${phoneFrameBase} border-white/[0.16] bg-gradient-to-b from-[#1C2029] via-[#101218] to-[#08090C] shadow-[inset_0_1px_0_rgba(255,255,255,0.16),0_26px_64px_-16px_rgba(0,0,0,0.92)]`
    : `${phoneFrameBase} border-[#0B0E17]/18 bg-[#0B0E17] shadow-[0_22px_48px_-14px_rgba(11,14,23,0.26)]`;
  const centerPhoneFrameClass = isDarkTheme
    ? `${phoneFrameBase} border-white/[0.24] md:border-white/[0.28] bg-gradient-to-b from-[#252A36] via-[#12151C] to-[#08090C] shadow-[inset_0_1px_0_rgba(255,255,255,0.24),0_30px_76px_-14px_rgba(0,0,0,0.95)]`
    : `${phoneFrameBase} border-[#0B0E17]/20 md:border-[#0B0E17]/32 bg-[#0B0E17] shadow-[0_24px_54px_-14px_rgba(11,14,23,0.32)]`;
  const phoneImgClass =
    'w-[276px] rounded-[1.75rem] md:h-[492px] md:w-auto md:rounded-[1.7rem]';

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Platform Switcher Tabs (Unified for Desktop & Mobile, default iOS) */}
      <div className="mb-4 flex justify-center">
        <div
          role="tablist"
          aria-label="Platform"
          className="inline-flex rounded-xl border border-brand-border bg-brand-card p-1"
        >
          {(
            [
              { id: 'ios', label: 'iOS' },
              { id: 'android', label: 'Android' },
              { id: 'watch', label: 'Apple Watch' },
            ] as const
          ).map((tab) => (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={platform === tab.id}
              onClick={() => setPlatform(tab.id)}
              className={`touch-manipulation rounded-lg px-4 py-1.5 text-xs font-semibold transition-colors sm:text-sm ${
                platform === tab.id
                  ? 'bg-brand-pillBg text-brand-pillFg shadow-sm'
                  : 'text-brand-inkSec hover:text-brand-ink'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* Mobile-Only 3-Screen Slot Switcher (Sidebar / Home / Chat) */}
      <div className="mb-4 flex justify-center md:hidden">
        <div className="inline-flex gap-1.5">
          {activeSlots.map((slot, idx) => {
            const slotIdx = idx as SlotIndex;
            return (
              <button
                key={slot.defaultScreen}
                type="button"
                onClick={() => setMobileSlot(slotIdx)}
                className={`touch-manipulation rounded-lg border px-3 py-1 text-xs font-medium transition-colors ${
                  mobileSlot === slotIdx
                    ? 'border-brand-accentBorder bg-brand-accentSoft text-brand-accentText'
                    : 'border-brand-border bg-brand-card text-brand-inkSec'
                }`}
              >
                {isZh ? slot.tabZh : slot.tabEn}
              </button>
            );
          })}
        </div>
      </div>

      {/* Interactive Hint & Controls (incl. Live Obsidian Dark / Ion Porcelain Light Demo Switcher) */}
      <div className="mb-7 flex flex-wrap items-center justify-center gap-2">
        <span className="inline-flex items-center gap-2 rounded-full border border-brand-border bg-brand-card px-3.5 py-1.5 text-xs text-brand-inkSec">
          <Pointer className="h-3.5 w-3.5 text-brand-accentText" />
          <span className="hidden md:inline">
            {isZh
              ? '三个界面均可直接点击，体验抽屉、首页与会话交互'
              : 'Click inside any of the 3 screens to try real app flows'}
          </span>
          <span className="md:hidden">
            {isZh ? '点击屏幕内按钮体验真实交互' : 'Tap buttons inside the screen to try real flows'}
          </span>
        </span>

        <button
          type="button"
          onClick={toggleTheme}
          className="inline-flex touch-manipulation items-center gap-1.5 rounded-full border border-brand-border bg-brand-card px-3 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
        >
          {isDarkTheme ? (
            <Sun className="h-3 w-3 text-brand-accentText" />
          ) : (
            <Moon className="h-3 w-3 text-brand-accentText" />
          )}
          <span>
            {isDarkTheme
              ? isZh
                ? '预览冰川白亮色'
                : 'Preview Porcelain Light'
              : isZh
                ? '切回曜石黑主调'
                : 'Back to Obsidian Dark'}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setShowHotspots((v) => !v)}
          className={`inline-flex touch-manipulation items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-medium transition-colors ${
            showHotspots
              ? 'border-brand-accentBorder bg-brand-accentSoft text-brand-accentText'
              : 'border-brand-border bg-brand-card text-brand-inkSec hover:border-brand-borderStrong hover:text-brand-ink'
          }`}
        >
          <Eye className="h-3 w-3" />
          <span>
            {isZh
              ? showHotspots
                ? '隐藏热区'
                : '显示可点区'
              : showHotspots
                ? 'Hide hints'
                : 'Show tap areas'}
          </span>
        </button>

        {isModified && (
          <button
            type="button"
            onClick={resetCurrentPlatform}
            className="inline-flex touch-manipulation items-center gap-1.5 rounded-full border border-brand-border bg-brand-card px-3 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
          >
            <RotateCcw className="h-3 w-3" />
            <span>{isZh ? '重置' : 'Reset'}</span>
          </button>
        )}
      </div>

      {/* 3 Same-Platform Interactive Devices Side-by-Side on Desktop (1 Active Slot on Mobile) */}
      <div className="relative">
        {isDarkTheme && (
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -inset-x-6 -top-8 bottom-4 -z-10 rounded-[3rem] opacity-90"
            style={{
              background:
                'radial-gradient(ellipse 68% 58% at 50% 42%, rgba(255, 255, 255, 0.065) 0%, rgba(142, 180, 255, 0.04) 42%, transparent 74%)',
            }}
          />
        )}
        <div className="flex flex-col items-center justify-center gap-6 md:flex-row md:items-stretch lg:gap-8">
        {([0, 1, 2] as const).map((slotIdx) => {
          const screenKey = activeScreenKeys[slotIdx];
          const screen =
            screenMap[screenKey] ?? screenMap[activeSlots[slotIdx].defaultScreen];
          const decision = screenKey === 'chat' ? activeDecisions[slotIdx] : null;
          const isCenter = slotIdx === 1;

          return (
            <figure
              key={`${platform}-${slotIdx}`}
              className={`flex-col items-center justify-between ${
                mobileSlot === slotIdx ? 'flex' : 'hidden md:flex'
              }`}
            >
              <div className="flex flex-1 items-center justify-center">
                {platform === 'watch' ? (
                  <AppleWatchHardwareFrame
                    screen={screen}
                    onNavigate={(target) => handleSlotNavigate(slotIdx, target)}
                    showHotspots={showHotspots}
                    isZh={isZh}
                    isDarkTheme={isDarkTheme}
                  />
                ) : (
                  <InteractiveScreen
                    screen={screen}
                    preferLightScreen={preferLightScreen}
                    onNavigate={(target) => handleSlotNavigate(slotIdx, target)}
                    onDecision={(d) => handleSlotDecision(slotIdx, d)}
                    decision={decision}
                    onClearDecision={() => handleSlotDecision(slotIdx, null)}
                    showHotspots={showHotspots}
                    isZh={isZh}
                    frameClass={isCenter ? centerPhoneFrameClass : phoneFrameClass}
                    imgClass={phoneImgClass}
                  />
                )}
              </div>
              <figcaption className="mt-3.5 text-xs font-medium text-brand-inkSec">
                {isZh ? screen.labelZh : screen.labelEn}
              </figcaption>
            </figure>
          );
        })}
        </div>
      </div>
    </section>
  );
}
