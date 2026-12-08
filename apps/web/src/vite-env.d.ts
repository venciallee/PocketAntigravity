/// <reference types="vite/client" />

declare module '@repo/*?raw' {
  const content: string;
  export default content;
}

declare module '@repo/*.png' {
  const src: string;
  export default src;
}

declare module '@repo/*.svg' {
  const src: string;
  export default src;
}
