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
import iosPluginsImg from '@repo/docs/images/screenshots/ios/ue14-rules-and-skills.png';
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
import androidPluginsImg from '@repo/docs/images/screenshots/android/ue14-rules-and-skills.png';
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

interface QuickPill {
  key: string;
  en: string;
  zh: string;
}

const IOS_QUICK_PILLS: QuickPill[] = [
  { key: 'chat', en: 'Chat', zh: '对话审批' },
  { key: 'home', en: 'Home', zh: '主页' },
  { key: 'diff', en: 'Diff', zh: 'Diff' },
  { key: 'plan', en: 'Plan', zh: '计划' },
  { key: 'drawer', en: 'Drawer', zh: '抽屉' },
  { key: 'settings', en: 'Settings', zh: '设置' },
];

const ANDROID_QUICK_PILLS: QuickPill[] = [
  { key: 'home', en: 'Home', zh: '主页' },
  { key: 'chat', en: 'Chat', zh: '对话审批' },
  { key: 'diff', en: 'Diff', zh: 'Diff' },
  { key: 'plan', en: 'Plan', zh: '计划' },
  { key: 'drawer', en: 'Drawer', zh: '抽屉' },
  { key: 'settings', en: 'Settings', zh: '设置' },
];

const WATCH_QUICK_PILLS: QuickPill[] = [
  { key: 'approval', en: 'Approval', zh: '审批' },
  { key: 'sessions', en: 'Sessions', zh: '会话' },
  { key: 'changes', en: 'Changes', zh: '变更' },
  { key: 'voice', en: 'Voice', zh: '语音' },
  { key: 'devices', en: 'Devices', zh: '设备' },
];

const IOS_SCREENS: Record<string, ScreenNode> = {
  chat: {
    src: iosChatImg,
    lightSrc: iosChatLightImg,
    labelEn: 'iOS · Cascade Chat & Approval',
    labelZh: 'iOS · 对话流与审批门控',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '15%', height: '7%', target: 'home' },
      { id: 'diff', label: 'Changed Files (+128 -14)', left: '61%', top: '6.5%', width: '25%', height: '7%', target: 'diff' },
      { id: 'overview', label: 'Conversation Overview', left: '86%', top: '6.5%', width: '12%', height: '7%', target: 'overview' },
      { id: 'plan', label: 'Implementation Plan', left: '4%', top: '24%', width: '92%', height: '8%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '5%', top: '61.5%', width: '44%', height: '7%', action: 'deny' },
      { id: 'allow', label: 'Allow Command (Face ID)', left: '51%', top: '61.5%', width: '44%', height: '7%', action: 'approve' },
      { id: 'add-context', label: 'Add Context', left: '4%', top: '88%', width: '13%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Model & Thinking Effort', left: '17%', top: '88%', width: '42%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  home: {
    src: iosHomeImg,
    lightSrc: iosHomeLightImg,
    labelEn: 'iOS · Agents Home',
    labelZh: 'iOS · 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '2%', top: '7%', width: '15%', height: '7%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '83%', top: '7%', width: '15%', height: '7%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '64%', width: '92%', height: '7%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '4%', top: '88%', width: '13%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Model & Thinking Effort', left: '18%', top: '88%', width: '40%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  drawer: {
    src: iosDrawerImg,
    labelEn: 'iOS · Sidebar Drawer',
    labelZh: 'iOS · 侧边会话抽屉',
    hotspots: [
      { id: 'close-icon', label: 'Close Drawer', left: '2%', top: '7%', width: '15%', height: '6.5%', target: 'home' },
      { id: 'search', label: 'Global Search', left: '67%', top: '7%', width: '15%', height: '6.5%', target: 'search' },
      { id: 'automations', label: 'Automations', left: '3%', top: '20%', width: '76%', height: '6%', target: 'automations' },
      { id: 'plugins', label: 'Plugins & Skills', left: '3%', top: '26.5%', width: '76%', height: '6%', target: 'plugins' },
      { id: 'session', label: 'Add rate limiter → Chat', left: '3%', top: '54.5%', width: '76%', height: '6.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '89%', width: '76%', height: '7%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  overview: {
    src: iosOverviewImg,
    labelEn: 'iOS · Conversation Overview',
    labelZh: 'iOS · 对话概览',
    hotspots: [
      { id: 'done', label: 'Done', left: '74%', top: '6.5%', width: '23%', height: '7%', target: 'chat' },
      { id: 'diff', label: 'View All Changed Files', left: '6%', top: '37.5%', width: '88%', height: '7.5%', target: 'diff' },
      { id: 'plan', label: 'Implementation Plan', left: '6%', top: '52%', width: '88%', height: '8.5%', target: 'plan' },
    ],
  },
  diff: {
    src: iosDiffImg,
    lightSrc: iosDiffLightImg,
    labelEn: 'iOS · Changed Files & Diff',
    labelZh: 'iOS · 变更文件与 Diff',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'chat' },
    ],
  },
  plan: {
    src: iosPlanImg,
    labelEn: 'iOS · Implementation Plan',
    labelZh: 'iOS · 实施计划评审',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '88%', width: '92%', height: '8%', target: 'chat' },
    ],
  },
  automations: {
    src: iosAutomationsImg,
    labelEn: 'iOS · Automations Hub',
    labelZh: 'iOS · 自动化任务',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  plugins: {
    src: iosPluginsImg,
    labelEn: 'iOS · Rules, Skills & Plugins',
    labelZh: 'iOS · 规则与插件',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  settings: {
    src: iosSettingsImg,
    lightSrc: iosSettingsLightImg,
    labelEn: 'iOS · Settings',
    labelZh: 'iOS · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  search: {
    src: iosSearchImg,
    labelEn: 'iOS · Global Search',
    labelZh: 'iOS · 全局搜索',
    hotspots: [
      { id: 'close', label: 'Close Search', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home', subtle: true },
      { id: 'result', label: 'Open Session', left: '4%', top: '24%', width: '92%', height: '30%', target: 'chat' },
    ],
  },
  addContext: {
    src: iosAddContextImg,
    labelEn: 'iOS · Add Context Menu',
    labelZh: 'iOS · 添加上下文',
    hotspots: [
      { id: 'dismiss', label: 'Close Menu', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Context', left: '4%', top: '44%', width: '70%', height: '34%', target: 'chat' },
    ],
  },
  model: {
    src: iosModelImg,
    labelEn: 'iOS · Model & Effort',
    labelZh: 'iOS · 模型与思考深度',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
  permissions: {
    src: iosPermissionsImg,
    labelEn: 'iOS · Permissions Preset',
    labelZh: 'iOS · 权限预设',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Preset', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
};

const ANDROID_SCREENS: Record<string, ScreenNode> = {
  home: {
    src: androidHomeImg,
    lightSrc: androidHomeLightImg,
    labelEn: 'Android · Material 3 Home',
    labelZh: 'Android · Material 3 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '2%', top: '5.5%', width: '16%', height: '7%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '82%', top: '5.5%', width: '16%', height: '7%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '71%', width: '92%', height: '7%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '4%', top: '88%', width: '14%', height: '7%', target: 'addContext' },
      { id: 'model', label: 'Model & Effort', left: '18%', top: '88%', width: '42%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '61%', top: '88%', width: '13%', height: '7%', target: 'permissions' },
    ],
  },
  chat: {
    src: androidChatImg,
    lightSrc: androidChatLightImg,
    labelEn: 'Android · Cascade Chat & Approval',
    labelZh: 'Android · 对话流与审批',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '16%', height: '7%', target: 'home' },
      { id: 'diff', label: 'Changed Files', left: '60%', top: '5.5%', width: '26%', height: '7%', target: 'diff' },
      { id: 'plan', label: 'Implementation Plan', left: '4%', top: '24%', width: '92%', height: '7.5%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '5%', top: '59.5%', width: '44%', height: '7%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '51%', top: '59.5%', width: '44%', height: '7%', action: 'approve' },
      { id: 'model', label: 'Model & Effort', left: '16%', top: '88%', width: '43%', height: '7%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '60%', top: '88%', width: '14%', height: '7%', target: 'permissions' },
    ],
  },
  drawer: {
    src: androidDrawerImg,
    labelEn: 'Android · Sidebar Drawer',
    labelZh: 'Android · 侧边会话抽屉',
    hotspots: [
      { id: 'automations', label: 'Automations', left: '3%', top: '19.5%', width: '76%', height: '6%', target: 'automations' },
      { id: 'plugins', label: 'Plugins & Skills', left: '3%', top: '26%', width: '76%', height: '6%', target: 'plugins' },
      { id: 'session', label: 'Add rate limiter → Chat', left: '3%', top: '52.5%', width: '76%', height: '6.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '88%', width: '76%', height: '7.5%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  diff: {
    src: androidDiffImg,
    lightSrc: androidDiffLightImg,
    labelEn: 'Android · Changed Files & Diff',
    labelZh: 'Android · 变更文件与 Diff',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'chat' },
    ],
  },
  plan: {
    src: androidPlanImg,
    labelEn: 'Android · Implementation Plan',
    labelZh: 'Android · 实施计划评审',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '88%', width: '92%', height: '8%', target: 'chat' },
    ],
  },
  automations: {
    src: androidAutomationsImg,
    labelEn: 'Android · Automations Hub',
    labelZh: 'Android · 自动化任务',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  plugins: {
    src: androidPluginsImg,
    labelEn: 'Android · Rules, Skills & Plugins',
    labelZh: 'Android · 规则与插件',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  settings: {
    src: androidSettingsImg,
    lightSrc: androidSettingsLightImg,
    labelEn: 'Android · Settings',
    labelZh: 'Android · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  search: {
    src: androidSearchImg,
    labelEn: 'Android · Global Search',
    labelZh: 'Android · 全局搜索',
    hotspots: [
      { id: 'close', label: 'Close Search', left: '0%', top: '0%', width: '100%', height: '18%', target: 'home', subtle: true },
      { id: 'result', label: 'Open Session', left: '4%', top: '24%', width: '92%', height: '30%', target: 'chat' },
    ],
  },
  addContext: {
    src: androidAddContextImg,
    labelEn: 'Android · Add Context Menu',
    labelZh: 'Android · 添加上下文',
    hotspots: [
      { id: 'dismiss', label: 'Close Menu', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Context', left: '4%', top: '44%', width: '70%', height: '34%', target: 'home' },
    ],
  },
  model: {
    src: androidModelImg,
    labelEn: 'Android · Model & Effort',
    labelZh: 'Android · 模型与思考深度',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'home', subtle: true },
      { id: 'pick', label: 'Select Model', left: '4%', top: '46%', width: '92%', height: '48%', target: 'home', subtle: true },
    ],
  },
  permissions: {
    src: androidPermissionsImg,
    labelEn: 'Android · Permissions Preset',
    labelZh: 'Android · 权限预设',
    hotspots: [
      { id: 'dismiss', label: 'Done', left: '0%', top: '0%', width: '100%', height: '42%', target: 'chat', subtle: true },
      { id: 'pick', label: 'Select Preset', left: '4%', top: '46%', width: '92%', height: '48%', target: 'chat', subtle: true },
    ],
  },
};

const WATCH_SCREENS: Record<string, ScreenNode> = {
  approval: {
    src: watchApprovalImg,
    labelEn: 'Apple Watch · Wrist Approval',
    labelZh: 'Apple Watch · 抬手审批',
    hotspots: [
      { id: 'details', label: 'Show Details → Changed Files', left: '6%', top: '54%', width: '62%', height: '14%', target: 'changes' },
      { id: 'allow', label: 'Allow → Sessions', left: '5%', top: '70%', width: '90%', height: '15%', target: 'sessions' },
      { id: 'deny', label: 'Deny → Sessions', left: '5%', top: '86%', width: '90%', height: '13%', target: 'sessions' },
    ],
  },
  sessions: {
    src: watchSessionsImg,
    labelEn: 'Apple Watch · Active Sessions',
    labelZh: 'Apple Watch · 活跃会话',
    hotspots: [
      { id: 'devices', label: 'Online Devices', left: '3%', top: '13%', width: '25%', height: '18%', target: 'devices' },
      { id: 'voice', label: 'Voice Task', left: '74%', top: '13%', width: '24%', height: '18%', target: 'voice' },
      { id: 'approval', label: 'Rate Limiter → Approve', left: '4%', top: '39%', width: '92%', height: '20%', target: 'approval' },
      { id: 'chat', label: 'Chat Stream', left: '4%', top: '60%', width: '92%', height: '19%', target: 'chat' },
    ],
  },
  changes: {
    src: watchChangesImg,
    labelEn: 'Apple Watch · Changed Files',
    labelZh: 'Apple Watch · 变更文件',
    hotspots: [
      { id: 'back', label: 'Back to Approval', left: '0%', top: '0%', width: '100%', height: '100%', target: 'approval', subtle: true },
    ],
  },
  devices: {
    src: watchDevicesImg,
    labelEn: 'Apple Watch · Online Devices',
    labelZh: 'Apple Watch · 在线主机',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
  voice: {
    src: watchVoiceImg,
    labelEn: 'Apple Watch · Voice Input',
    labelZh: 'Apple Watch · 语音派发任务',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
  chat: {
    src: watchChatImg,
    labelEn: 'Apple Watch · Chat Stream',
    labelZh: 'Apple Watch · 对话进度',
    hotspots: [
      { id: 'back', label: 'Back to Sessions', left: '0%', top: '0%', width: '100%', height: '100%', target: 'sessions', subtle: true },
    ],
  },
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

function QuickPillBar({
  pills,
  activeKey,
  onSelect,
  isZh,
}: {
  pills: QuickPill[];
  activeKey: string;
  onSelect: (key: string) => void;
  isZh: boolean;
}) {
  return (
    <div className="mt-3 flex flex-wrap items-center justify-center gap-1.5 md:hidden">
      {pills.map((pill) => (
        <button
          key={pill.key}
          type="button"
          onClick={() => onSelect(pill.key)}
          className={`touch-manipulation rounded-lg border px-2.5 py-1 text-xs font-medium transition-colors ${
            activeKey === pill.key
              ? 'border-brand-accentBorder bg-brand-pillBg text-brand-pillFg'
              : 'border-brand-border bg-brand-card text-brand-inkSec active:bg-brand-elevated'
          }`}
        >
          {isZh ? pill.zh : pill.en}
        </button>
      ))}
    </div>
  );
}

export function InteractiveDeviceShowcase() {
  const { locale } = useI18n();
  const { theme, toggleTheme } = useTheme();
  const isZh = locale === 'zh-CN';
  const preferLightScreen = theme === 'light';

  const [mobileDevice, setMobileDevice] = useState<'ios' | 'android' | 'watch'>('ios');
  const [showHotspots, setShowHotspots] = useState(false);

  const [iosKey, setIosKey] = useState('chat');
  const [androidKey, setAndroidKey] = useState('home');
  const [watchKey, setWatchKey] = useState('approval');
  const [iosDecision, setIosDecision] = useState<'approve' | 'deny' | null>(null);
  const [androidDecision, setAndroidDecision] = useState<'approve' | 'deny' | null>(null);

  const isModified =
    iosKey !== 'chat' ||
    androidKey !== 'home' ||
    watchKey !== 'approval' ||
    iosDecision !== null ||
    androidDecision !== null;

  const resetAll = () => {
    setIosKey('chat');
    setAndroidKey('home');
    setWatchKey('approval');
    setIosDecision(null);
    setAndroidDecision(null);
  };

  const iosScreen = IOS_SCREENS[iosKey] ?? IOS_SCREENS.chat;
  const androidScreen = ANDROID_SCREENS[androidKey] ?? ANDROID_SCREENS.home;
  const watchScreen = WATCH_SCREENS[watchKey] ?? WATCH_SCREENS.approval;

  const bezelShadowClass =
    theme === 'dark'
      ? 'border-[#242E45] bg-[#06070A] shadow-[0_24px_54px_-14px_rgba(0,0,0,0.78)]'
      : 'border-[#0B0E17]/20 bg-[#0B0E17] shadow-[0_22px_48px_-14px_rgba(11,14,23,0.28)]';

  const centerBezelClass =
    theme === 'dark'
      ? 'border-[#8EB4FF]/35 bg-[#06070A] shadow-[0_24px_56px_-12px_rgba(37,92,230,0.22)]'
      : 'border-[#255CE6]/35 bg-[#0B0E17] shadow-[0_22px_50px_-12px_rgba(37,92,230,0.22)]';

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Mobile-Only Device Switcher */}
      <div className="mb-4 flex justify-center md:hidden">
        <div className="inline-flex rounded-xl border border-brand-border bg-brand-card p-1">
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
              onClick={() => setMobileDevice(tab.id)}
              className={`touch-manipulation rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors ${
                mobileDevice === tab.id
                  ? 'bg-brand-pillBg text-brand-pillFg shadow-sm'
                  : 'text-brand-inkSec'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* Interactive Hint & Controls (incl. Live Obsidian Dark / Ion Porcelain Light Demo Switcher) */}
      <div className="mb-6 flex flex-wrap items-center justify-center gap-2">
        <span className="inline-flex items-center gap-2 rounded-full border border-brand-border bg-brand-card px-3.5 py-1.5 text-xs text-brand-inkSec">
          <Pointer className="h-3.5 w-3.5 text-brand-accentText" />
          <span className="hidden md:inline">
            {isZh
              ? '移入设备查看可点区域，体验真实 App 交互'
              : 'Hover a device to reveal interactive areas and try real app flows'}
          </span>
          <span className="md:hidden">
            {isZh ? '点击屏幕按钮或下方标签体验真实交互' : 'Tap buttons inside the screen or pills below'}
          </span>
        </span>

        <button
          type="button"
          onClick={toggleTheme}
          className="inline-flex touch-manipulation items-center gap-1.5 rounded-full border border-brand-border bg-brand-card px-3 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
        >
          {theme === 'dark' ? (
            <Sun className="h-3 w-3 text-brand-accentText" />
          ) : (
            <Moon className="h-3 w-3 text-brand-accentText" />
          )}
          <span>
            {theme === 'dark'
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
          <span>{isZh ? (showHotspots ? '隐藏热区' : '显示可点区') : showHotspots ? 'Hide hints' : 'Show tap areas'}</span>
        </button>

        {isModified && (
          <button
            type="button"
            onClick={resetAll}
            className="inline-flex touch-manipulation items-center gap-1.5 rounded-full border border-brand-border bg-brand-card px-3 py-1.5 text-xs font-medium text-brand-inkSec transition-colors hover:border-brand-borderStrong hover:text-brand-ink"
          >
            <RotateCcw className="h-3 w-3" />
            <span>{isZh ? '重置' : 'Reset'}</span>
          </button>
        )}
      </div>

      {/* Responsive Showcase */}
      <div className="flex flex-col items-center justify-center gap-5 md:flex-row md:items-end lg:gap-7">
        {/* iOS */}
        <figure className={`flex-col items-center ${mobileDevice === 'ios' ? 'flex' : 'hidden md:flex'}`}>
          <InteractiveScreen
            screen={iosScreen}
            preferLightScreen={preferLightScreen}
            onNavigate={(target) => {
              setIosDecision(null);
              setIosKey(target);
            }}
            onDecision={setIosDecision}
            decision={iosKey === 'chat' ? iosDecision : null}
            onClearDecision={() => setIosDecision(null)}
            showHotspots={showHotspots}
            isZh={isZh}
            frameClass={`overflow-hidden rounded-[2.1rem] border-2 p-1.5 ${bezelShadowClass}`}
            imgClass="w-[280px] rounded-[1.7rem] md:w-[238px] md:rounded-[1.6rem]"
          />
          <figcaption className="mt-3 text-xs font-medium text-brand-inkSec">
            {isZh ? iosScreen.labelZh : iosScreen.labelEn}
          </figcaption>
          <QuickPillBar
            pills={IOS_QUICK_PILLS}
            activeKey={iosKey}
            onSelect={(k) => {
              setIosDecision(null);
              setIosKey(k);
            }}
            isZh={isZh}
          />
        </figure>

        {/* Android */}
        <figure className={`flex-col items-center ${mobileDevice === 'android' ? 'flex' : 'hidden md:flex'}`}>
          <InteractiveScreen
            screen={androidScreen}
            preferLightScreen={preferLightScreen}
            onNavigate={(target) => {
              setAndroidDecision(null);
              setAndroidKey(target);
            }}
            onDecision={setAndroidDecision}
            decision={androidKey === 'chat' ? androidDecision : null}
            onClearDecision={() => setAndroidDecision(null)}
            showHotspots={showHotspots}
            isZh={isZh}
            frameClass={`overflow-hidden rounded-[2.1rem] border-2 p-1.5 ${centerBezelClass}`}
            imgClass="w-[280px] rounded-[1.7rem] md:w-[238px] md:rounded-[1.6rem]"
          />
          <figcaption className="mt-3 text-xs font-medium text-brand-inkSec">
            {isZh ? androidScreen.labelZh : androidScreen.labelEn}
          </figcaption>
          <QuickPillBar
            pills={ANDROID_QUICK_PILLS}
            activeKey={androidKey}
            onSelect={(k) => {
              setAndroidDecision(null);
              setAndroidKey(k);
            }}
            isZh={isZh}
          />
        </figure>

        {/* Apple Watch */}
        <figure className={`flex-col items-center ${mobileDevice === 'watch' ? 'flex' : 'hidden md:flex'}`}>
          <InteractiveScreen
            screen={watchScreen}
            preferLightScreen={false}
            onNavigate={setWatchKey}
            showHotspots={showHotspots}
            isZh={isZh}
            frameClass={`overflow-hidden rounded-[2.35rem] border-2 p-2 ${bezelShadowClass}`}
            imgClass="w-[220px] rounded-[1.85rem] md:w-[190px] md:rounded-[1.75rem]"
          />
          <figcaption className="mt-3 text-xs font-medium text-brand-inkSec">
            {isZh ? watchScreen.labelZh : watchScreen.labelEn}
          </figcaption>
          <QuickPillBar
            pills={WATCH_QUICK_PILLS}
            activeKey={watchKey}
            onSelect={setWatchKey}
            isZh={isZh}
          />
        </figure>
      </div>
    </section>
  );
}
