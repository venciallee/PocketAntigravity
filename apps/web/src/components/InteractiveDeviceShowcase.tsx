import { useState } from 'react';
import { Check, Eye, Pointer, RotateCcw, XCircle } from 'lucide-react';

import iosHomeImg from '@repo/docs/images/screenshots/ios/ue01-agents-home.png';
import iosDrawerImg from '@repo/docs/images/screenshots/ios/ue01b-sidebar-drawer.png';
import iosSearchImg from '@repo/docs/images/screenshots/ios/ue01c-global-search.png';
import iosAutomationsImg from '@repo/docs/images/screenshots/ios/ue06-automations.png';
import iosChatImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer.png';
import iosPermissionsImg from '@repo/docs/images/screenshots/ios/ue07b-permissions-preset.png';
import iosOverviewImg from '@repo/docs/images/screenshots/ios/ue07c-conversation-overview.png';
import iosAddContextImg from '@repo/docs/images/screenshots/ios/ue08-add-context.png';
import iosModelImg from '@repo/docs/images/screenshots/ios/ue09-model-and-mode.png';
import iosPlanImg from '@repo/docs/images/screenshots/ios/ue11-plan-review.png';
import iosDiffImg from '@repo/docs/images/screenshots/ios/ue12-turn-diff-review.png';
import iosSettingsImg from '@repo/docs/images/screenshots/ios/ue15-settings.png';

import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import androidDrawerImg from '@repo/docs/images/screenshots/android/ue01b-sidebar-drawer.png';
import androidSearchImg from '@repo/docs/images/screenshots/android/ue01c-global-search.png';
import androidAutomationsImg from '@repo/docs/images/screenshots/android/ue06-automations.png';
import androidChatImg from '@repo/docs/images/screenshots/android/ue07-chat-and-composer.png';
import androidPermissionsImg from '@repo/docs/images/screenshots/android/ue07b-permissions-preset.png';
import androidAddContextImg from '@repo/docs/images/screenshots/android/ue08-add-context.png';
import androidModelImg from '@repo/docs/images/screenshots/android/ue09-model-and-mode.png';
import androidPlanImg from '@repo/docs/images/screenshots/android/ue11-plan-review.png';
import androidDiffImg from '@repo/docs/images/screenshots/android/ue12-turn-diff-review.png';
import androidSettingsImg from '@repo/docs/images/screenshots/android/ue15-settings.png';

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
  target?: string;
  action?: 'approve' | 'deny';
  subtle?: boolean;
}

interface ScreenNode {
  src: string;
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
  { key: 'diff', en: 'Changes', zh: '代码改动' },
  { key: 'plan', en: 'Plan', zh: '计划' },
  { key: 'drawer', en: 'Sidebar', zh: '侧边栏' },
  { key: 'settings', en: 'Settings', zh: '设置' },
];

const ANDROID_QUICK_PILLS: QuickPill[] = [
  { key: 'home', en: 'Home', zh: '主页' },
  { key: 'chat', en: 'Chat', zh: '对话审批' },
  { key: 'diff', en: 'Changes', zh: '代码改动' },
  { key: 'plan', en: 'Plan', zh: '计划' },
  { key: 'drawer', en: 'Sidebar', zh: '侧边栏' },
  { key: 'settings', en: 'Settings', zh: '设置' },
];

const WATCH_QUICK_PILLS: QuickPill[] = [
  { key: 'approval', en: 'Approval', zh: '审批' },
  { key: 'sessions', en: 'Sessions', zh: '会话' },
  { key: 'changes', en: 'Changes', zh: '改动' },
  { key: 'voice', en: 'Voice', zh: '语音' },
  { key: 'devices', en: 'Devices', zh: '设备' },
];

const IOS_SCREENS: Record<string, ScreenNode> = {
  chat: {
    src: iosChatImg,
    labelEn: 'iOS · Chat & Approval',
    labelZh: 'iOS · 对话与审批',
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
    labelEn: 'iOS · Home',
    labelZh: 'iOS · 主页',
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
    labelZh: 'iOS · 侧边栏',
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
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  settings: {
    src: iosSettingsImg,
    labelEn: 'iOS · Settings',
    labelZh: 'iOS · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '6.5%', width: '18%', height: '7%', target: 'home' },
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
    labelEn: 'Android · Home',
    labelZh: 'Android · 主页',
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
    labelEn: 'Android · Chat & Approval',
    labelZh: 'Android · 对话与审批',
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
    labelZh: 'Android · 侧边栏',
    hotspots: [
      { id: 'automations', label: 'Automations', left: '3%', top: '19.5%', width: '76%', height: '6%', target: 'automations' },
      { id: 'session', label: 'Open Conversation', left: '3%', top: '52.5%', width: '76%', height: '6.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '88%', width: '76%', height: '7.5%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  diff: {
    src: androidDiffImg,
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
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'home' },
    ],
  },
  settings: {
    src: androidSettingsImg,
    labelEn: 'Android · Settings',
    labelZh: 'Android · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '2%', top: '5.5%', width: '18%', height: '7%', target: 'home' },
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

function InteractiveScreen({
  screen,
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
  onNavigate: (target: string) => void;
  onDecision?: (decision: 'approve' | 'deny') => void;
  decision?: 'approve' | 'deny' | null;
  onClearDecision?: () => void;
  showHotspots: boolean;
  isZh: boolean;
  frameClass: string;
  imgClass: string;
}) {
  return (
    <div className={`group/device ${frameClass}`}>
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
            className={`absolute cursor-pointer touch-manipulation rounded-lg transition-all active:bg-blue-400/30 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-400 ${
              spot.subtle
                ? 'hover:bg-white/5'
                : showHotspots
                  ? 'bg-blue-400/10 ring-1 ring-blue-400/60 hover:bg-blue-400/20'
                  : 'group-hover/device:ring-1 group-hover/device:ring-blue-400/30 hover:bg-blue-400/15 hover:!ring-blue-400/80'
            }`}
          />
        ))}

        {/* In-page approval feedback overlay (stays inside Chat — never exits to desktop) */}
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
}: {
  screen: ScreenNode;
  onNavigate: (target: string) => void;
  showHotspots: boolean;
  isZh: boolean;
}) {
  return (
    <div className="relative flex flex-col items-center py-1">
      {/* Top Watch Strap */}
      <div
        aria-hidden="true"
        className="-mb-2 h-14 w-[108px] rounded-t-[1.35rem] border-x border-t border-white/[0.08] bg-gradient-to-b from-[#0E121B] via-[#151B27] to-[#1B2231] shadow-inner md:h-16 md:w-[104px]"
      />

      {/* Watch Case + Digital Crown + Side Button */}
      <div className="relative z-10">
        {/* Digital Crown */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[5px] top-[23%] h-8 w-[5px] rounded-r-[3px] border-y border-r border-white/20 bg-gradient-to-b from-slate-500 via-slate-700 to-slate-600 shadow"
        />
        {/* Side Button */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute -right-[3.5px] top-[52%] h-11 w-[3px] rounded-r-[2px] border-y border-r border-white/15 bg-slate-700/90"
        />

        <InteractiveScreen
          screen={screen}
          onNavigate={onNavigate}
          showHotspots={showHotspots}
          isZh={isZh}
          frameClass="overflow-hidden rounded-[2.45rem] border border-white/[0.16] bg-[#06080D] p-2.5 shadow-[0_24px_60px_-12px_rgba(0,0,0,0.85)] ring-1 ring-inset ring-white/[0.05]"
          imgClass="w-[204px] rounded-[1.85rem] md:w-[178px] md:rounded-[1.7rem]"
        />
      </div>

      {/* Bottom Watch Strap */}
      <div
        aria-hidden="true"
        className="-mt-2 h-14 w-[108px] rounded-b-[1.35rem] border-x border-b border-white/[0.08] bg-gradient-to-t from-[#0E121B] via-[#151B27] to-[#1B2231] shadow-inner md:h-16 md:w-[104px]"
      />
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
              ? 'border-blue-500/60 bg-blue-500/15 text-blue-300'
              : 'border-obsidian-700 bg-obsidian-850 text-slate-400 active:bg-obsidian-800'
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
  const isZh = locale === 'zh-CN';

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

  const phoneFrameClass =
    'overflow-hidden rounded-[2.2rem] border border-white/[0.15] bg-[#06080D] p-1.5 shadow-[0_24px_60px_-15px_rgba(0,0,0,0.85)] ring-1 ring-inset ring-white/[0.04]';
  const phoneImgClass =
    'w-[276px] rounded-[1.75rem] md:h-[496px] md:w-auto md:rounded-[1.7rem]';

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Mobile-Only Device Switcher */}
      <div className="mb-4 flex justify-center md:hidden">
        <div className="inline-flex rounded-xl border border-obsidian-700 bg-obsidian-850 p-1">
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
                  ? 'bg-obsidian-800 text-white shadow-sm'
                  : 'text-slate-400'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      </div>

      {/* Interactive Hint & Controls */}
      <div className="mb-7 flex flex-wrap items-center justify-center gap-2">
        <span className="inline-flex items-center gap-2 rounded-full border border-obsidian-700 bg-obsidian-850 px-3.5 py-1.5 text-xs text-slate-300">
          <Pointer className="h-3.5 w-3.5 text-blue-400" />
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
          onClick={() => setShowHotspots((v) => !v)}
          className={`inline-flex touch-manipulation items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs font-medium transition-colors ${
            showHotspots
              ? 'border-blue-500/60 bg-blue-500/15 text-blue-300'
              : 'border-obsidian-700 bg-obsidian-850 text-slate-300 hover:border-slate-500 hover:text-white'
          }`}
        >
          <Eye className="h-3 w-3" />
          <span>{isZh ? (showHotspots ? '隐藏热区' : '显示可点区') : showHotspots ? 'Hide hints' : 'Show tap areas'}</span>
        </button>

        {isModified && (
          <button
            type="button"
            onClick={resetAll}
            className="inline-flex touch-manipulation items-center gap-1.5 rounded-full border border-obsidian-700 bg-obsidian-850 px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-slate-500 hover:text-white"
          >
            <RotateCcw className="h-3 w-3" />
            <span>{isZh ? '重置' : 'Reset'}</span>
          </button>
        )}
      </div>

      {/* Balanced 3-Device Composition: uniform phone heights + centered watch silhouette + aligned bottom captions */}
      <div className="flex flex-col items-center justify-center gap-6 md:flex-row md:items-stretch lg:gap-9">
        {/* iOS */}
        <figure
          className={`flex-col items-center justify-between ${
            mobileDevice === 'ios' ? 'flex' : 'hidden md:flex'
          }`}
        >
          <div className="flex flex-1 items-center justify-center">
            <InteractiveScreen
              screen={iosScreen}
              onNavigate={(target) => {
                setIosDecision(null);
                setIosKey(target);
              }}
              onDecision={setIosDecision}
              decision={iosKey === 'chat' ? iosDecision : null}
              onClearDecision={() => setIosDecision(null)}
              showHotspots={showHotspots}
              isZh={isZh}
              frameClass={phoneFrameClass}
              imgClass={phoneImgClass}
            />
          </div>
          <figcaption className="mt-3.5 text-xs font-medium text-slate-400">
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
        <figure
          className={`flex-col items-center justify-between ${
            mobileDevice === 'android' ? 'flex' : 'hidden md:flex'
          }`}
        >
          <div className="flex flex-1 items-center justify-center">
            <InteractiveScreen
              screen={androidScreen}
              onNavigate={(target) => {
                setAndroidDecision(null);
                setAndroidKey(target);
              }}
              onDecision={setAndroidDecision}
              decision={androidKey === 'chat' ? androidDecision : null}
              onClearDecision={() => setAndroidDecision(null)}
              showHotspots={showHotspots}
              isZh={isZh}
              frameClass={phoneFrameClass}
              imgClass={phoneImgClass}
            />
          </div>
          <figcaption className="mt-3.5 text-xs font-medium text-slate-400">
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

        {/* Apple Watch (Vertically balanced beside the phones with strap + crown silhouette) */}
        <figure
          className={`flex-col items-center justify-between ${
            mobileDevice === 'watch' ? 'flex' : 'hidden md:flex'
          }`}
        >
          <div className="flex flex-1 items-center justify-center md:px-2">
            <AppleWatchHardwareFrame
              screen={watchScreen}
              onNavigate={setWatchKey}
              showHotspots={showHotspots}
              isZh={isZh}
            />
          </div>
          <figcaption className="mt-3.5 text-xs font-medium text-slate-400">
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
