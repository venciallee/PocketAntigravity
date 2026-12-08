const REPO_HOST = 'https://github.com';
const REPO_PATH = ['venciallee', 'PocketIon'].join('/');
const REPO_URL = `${REPO_HOST}/${REPO_PATH}`;

export const SITE_FLAGS = {
  /** Set to false once iOS, Apple Watch & Android are live on the stores. */
  appsComingSoon: true,
  /** Set to false once public releases start to reveal the live CHANGELOG.md timeline. */
  changelogComingSoon: true,
};

export const SITE_LINKS = {
  domain: 'https://pocketion.com',
  githubRepo: REPO_URL,
  githubIssues: `${REPO_URL}/issues`,
  githubReleases: `${REPO_URL}/releases`,
  iosDownload: `${REPO_URL}/releases`,
  androidDownload: `${REPO_URL}/releases`,
};
