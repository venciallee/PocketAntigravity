import { useState } from 'react';
import { Check, Pointer, RotateCcw, XCircle } from 'lucide-react';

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
import iosPluginsImg from '@repo/docs/images/screenshots/ios/ue14-rules-and-skills.png';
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
import androidPluginsImg from '@repo/docs/images/screenshots/android/ue14-rules-and-skills.png';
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
  /** Subtle backdrop tap areas (e.g. closing sheets) don't need a hover outline */
  subtle?: boolean;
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
      { id: 'back', label: 'Back to Home', left: '3%', top: '7.5%', width: '12%', height: '5.5%', target: 'home' },
      { id: 'diff', label: 'Changed Files (+128 -14)', left: '63%', top: '7.5%', width: '23%', height: '5.5%', target: 'diff' },
      { id: 'overview', label: 'Conversation Overview', left: '87%', top: '7.5%', width: '10%', height: '5.5%', target: 'overview' },
      { id: 'plan', label: 'Implementation Plan', left: '4%', top: '24.5%', width: '92%', height: '7%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '6%', top: '62%', width: '43%', height: '5.5%', action: 'deny' },
      { id: 'allow', label: 'Allow Command (Face ID)', left: '51%', top: '62%', width: '43%', height: '5.5%', action: 'approve' },
      { id: 'add-context', label: 'Add Context', left: '6%', top: '89%', width: '10%', height: '5%', target: 'addContext' },
      { id: 'model', label: 'Model & Thinking Effort', left: '17%', top: '89%', width: '40%', height: '5%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '62%', top: '89%', width: '10%', height: '5%', target: 'permissions' },
    ],
  },
  home: {
    src: iosHomeImg,
    labelEn: 'iOS · Agents Home',
    labelZh: 'iOS · 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '2%', top: '8%', width: '13%', height: '5.5%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '85%', top: '8%', width: '13%', height: '5.5%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '64.5%', width: '92%', height: '6%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '6%', top: '88.5%', width: '11%', height: '5%', target: 'addContext' },
      { id: 'model', label: 'Model & Thinking Effort', left: '18%', top: '88.5%', width: '38%', height: '5%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '62%', top: '88.5%', width: '10%', height: '5%', target: 'permissions' },
    ],
  },
  drawer: {
    src: iosDrawerImg,
    labelEn: 'iOS · Sidebar Drawer',
    labelZh: 'iOS · 侧边会话抽屉',
    hotspots: [
      { id: 'close-icon', label: 'Close Drawer', left: '3%', top: '8%', width: '12%', height: '5%', target: 'home' },
      { id: 'search', label: 'Global Search', left: '69%', top: '8%', width: '12%', height: '5%', target: 'search' },
      { id: 'automations', label: 'Automations', left: '3%', top: '20.5%', width: '76%', height: '5%', target: 'automations' },
      { id: 'plugins', label: 'Plugins & Skills', left: '3%', top: '26.5%', width: '76%', height: '5%', target: 'plugins' },
      { id: 'session', label: 'Add rate limiter → Chat', left: '3%', top: '55%', width: '76%', height: '5.5%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '90%', width: '76%', height: '6%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
    ],
  },
  overview: {
    src: iosOverviewImg,
    labelEn: 'iOS · Conversation Overview',
    labelZh: 'iOS · 对话概览',
    hotspots: [
      { id: 'done', label: 'Done', left: '77%', top: '7%', width: '20%', height: '6%', target: 'chat' },
      { id: 'diff', label: 'View All Changed Files', left: '6%', top: '38%', width: '88%', height: '6.5%', target: 'diff' },
      { id: 'plan', label: 'Implementation Plan', left: '6%', top: '52%', width: '88%', height: '8%', target: 'plan' },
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
  automations: {
    src: iosAutomationsImg,
    labelEn: 'iOS · Automations Hub',
    labelZh: 'iOS · 自动化任务',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '7.5%', width: '15%', height: '5.5%', target: 'home' },
    ],
  },
  plugins: {
    src: iosPluginsImg,
    labelEn: 'iOS · Rules, Skills & Plugins',
    labelZh: 'iOS · 规则与插件',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '7.5%', width: '15%', height: '5.5%', target: 'home' },
    ],
  },
  settings: {
    src: iosSettingsImg,
    labelEn: 'iOS · Settings',
    labelZh: 'iOS · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '7.5%', width: '15%', height: '5.5%', target: 'home' },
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
    labelEn: 'Android · Material 3 Home',
    labelZh: 'Android · Material 3 主页',
    hotspots: [
      { id: 'drawer', label: 'Sidebar Drawer', left: '4%', top: '6.5%', width: '12%', height: '5.5%', target: 'drawer' },
      { id: 'search', label: 'Global Search', left: '84%', top: '6.5%', width: '12%', height: '5.5%', target: 'search' },
      { id: 'approval', label: 'Needs Approval → Chat', left: '4%', top: '71.5%', width: '92%', height: '6%', target: 'chat' },
      { id: 'add-context', label: 'Add Context', left: '6%', top: '89%', width: '11%', height: '5.5%', target: 'addContext' },
      { id: 'model', label: 'Model & Effort', left: '18%', top: '89%', width: '42%', height: '5.5%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '62%', top: '89%', width: '10%', height: '5.5%', target: 'permissions' },
    ],
  },
  chat: {
    src: androidChatImg,
    labelEn: 'Android · Cascade Chat & Approval',
    labelZh: 'Android · 对话流与审批',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '6.5%', width: '13%', height: '5.5%', target: 'home' },
      { id: 'diff', label: 'Changed Files', left: '62%', top: '6.5%', width: '24%', height: '5.5%', target: 'diff' },
      { id: 'plan', label: 'Implementation Plan', left: '4%', top: '24%', width: '92%', height: '7%', target: 'plan' },
      { id: 'deny', label: 'Deny Command', left: '6%', top: '60%', width: '43%', height: '6%', action: 'deny' },
      { id: 'allow', label: 'Allow Command', left: '51%', top: '60%', width: '43%', height: '6%', action: 'approve' },
      { id: 'model', label: 'Model & Effort', left: '16%', top: '89%', width: '42%', height: '5.5%', target: 'model' },
      { id: 'perms', label: 'Permissions Preset', left: '62%', top: '89%', width: '10%', height: '5.5%', target: 'permissions' },
    ],
  },
  drawer: {
    src: androidDrawerImg,
    labelEn: 'Android · Sidebar Drawer',
    labelZh: 'Android · 侧边会话抽屉',
    hotspots: [
      { id: 'automations', label: 'Automations', left: '3%', top: '20%', width: '76%', height: '5.5%', target: 'automations' },
      { id: 'plugins', label: 'Plugins & Skills', left: '3%', top: '26%', width: '76%', height: '5.5%', target: 'plugins' },
      { id: 'session', label: 'Add rate limiter → Chat', left: '3%', top: '53%', width: '76%', height: '6%', target: 'chat' },
      { id: 'settings', label: 'Settings', left: '3%', top: '88%', width: '76%', height: '7%', target: 'settings' },
      { id: 'scrim', label: 'Back to Home', left: '82%', top: '0%', width: '18%', height: '100%', target: 'home', subtle: true },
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
  plan: {
    src: androidPlanImg,
    labelEn: 'Android · Implementation Plan',
    labelZh: 'Android · 实施计划评审',
    hotspots: [
      { id: 'back', label: 'Back to Chat', left: '3%', top: '6.5%', width: '14%', height: '5.5%', target: 'chat' },
      { id: 'proceed', label: 'Proceed', left: '4%', top: '89%', width: '92%', height: '6.5%', target: 'chat' },
    ],
  },
  automations: {
    src: androidAutomationsImg,
    labelEn: 'Android · Automations Hub',
    labelZh: 'Android · 自动化任务',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '6.5%', width: '15%', height: '5.5%', target: 'home' },
    ],
  },
  plugins: {
    src: androidPluginsImg,
    labelEn: 'Android · Rules, Skills & Plugins',
    labelZh: 'Android · 规则与插件',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '6.5%', width: '15%', height: '5.5%', target: 'home' },
    ],
  },
  settings: {
    src: androidSettingsImg,
    labelEn: 'Android · Settings',
    labelZh: 'Android · 设置',
    hotspots: [
      { id: 'back', label: 'Back to Home', left: '3%', top: '6.5%', width: '15%', height: '5.5%', target: 'home' },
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
      { id: 'details', label: 'Show Details → Changed Files', left: '8%', top: '55%', width: '58%', height: '12%', target: 'changes' },
      { id: 'allow', label: 'Allow → Sessions', left: '6%', top: '71%', width: '88%', height: '14%', target: 'sessions' },
      { id: 'deny', label: 'Deny → Sessions', left: '6%', top: '86%', width: '88%', height: '13%', target: 'sessions' },
    ],
  },
  sessions: {
    src: watchSessionsImg,
    labelEn: 'Apple Watch · Active Sessions',
    labelZh: 'Apple Watch · 活跃会话',
    hotspots: [
      { id: 'devices', label: 'Online Devices', left: '4%', top: '14%', width: '22%', height: '16%', target: 'devices' },
      { id: 'voice', label: 'Voice Task', left: '76%', top: '14%', width: '20%', height: '16%', target: 'voice' },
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
  onNavigate,
  onDecision,
  decision,
  onClearDecision,
  isZh,
  frameClass,
  imgClass,
}: {
  screen: ScreenNode;
  onNavigate: (target: string) => void;
  onDecision?: (decision: 'approve' | 'deny') => void;
  decision?: 'approve' | 'deny' | null;
  onClearDecision?: () => void;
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
            }}
            className={`absolute cursor-pointer rounded-lg transition-all focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-400 ${
              spot.subtle
                ? 'hover:bg-white/5'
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
            className={`absolute flex items-center justify-center gap-1.5 rounded-xl border px-3 py-2 text-[11px] font-semibold shadow-lg backdrop-blur-md transition-opacity hover:opacity-90 ${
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

export function InteractiveDeviceShowcase() {
  const { locale } = useI18n();
  const isZh = locale === 'zh-CN';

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

  return (
    <section className="mx-auto max-w-5xl px-4 pb-16 sm:px-6">
      {/* Interactive Hint Bar */}
      <div className="mb-6 flex flex-wrap items-center justify-center gap-3">
        <span className="inline-flex items-center gap-2 rounded-full border border-obsidian-700 bg-obsidian-850 px-3.5 py-1.5 text-xs text-slate-300">
          <Pointer className="h-3.5 w-3.5 text-blue-400" />
          <span>
            {isZh
              ? '移入设备查看可点区域，体验真实 App 交互'
              : 'Hover a device to reveal interactive areas and try real app flows'}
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
            onNavigate={(target) => {
              setIosDecision(null);
              setIosKey(target);
            }}
            onDecision={setIosDecision}
            decision={iosKey === 'chat' ? iosDecision : null}
            onClearDecision={() => setIosDecision(null)}
            isZh={isZh}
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
            onNavigate={(target) => {
              setAndroidDecision(null);
              setAndroidKey(target);
            }}
            onDecision={setAndroidDecision}
            decision={androidKey === 'chat' ? androidDecision : null}
            onClearDecision={() => setAndroidDecision(null)}
            isZh={isZh}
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
            onNavigate={setWatchKey}
            isZh={isZh}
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
