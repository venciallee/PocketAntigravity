import iosApprovalImg from '@repo/docs/images/screenshots/ios/ue07-chat-and-composer.png';
import androidHomeImg from '@repo/docs/images/screenshots/android/ue01-agents-home.png';
import watchApprovalImg from '@repo/docs/images/screenshots/watch/w08-approval-notification.png';

export interface ReleaseScreenshot {
  src: string;
  alt: string;
  caption: string;
}

/**
 * Optional visual attachments per release version (matched against `## vX.Y.Z`
 * headings in root `CHANGELOG.md`). Add screenshots here whenever a release
 * introduces new UI or interactive features.
 */
export const CHANGELOG_MEDIA: Record<string, ReleaseScreenshot[]> = {
  'v0.0.1': [
    { src: iosApprovalImg, alt: 'iOS Cascade Chat', caption: 'iOS' },
    { src: androidHomeImg, alt: 'Android Home', caption: 'Android' },
    { src: watchApprovalImg, alt: 'Apple Watch Approval', caption: 'Apple Watch' },
  ],
};
