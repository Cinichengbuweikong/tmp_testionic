import type { ITheme } from '@xterm/xterm';

/** 内置主题名。 */
export type XtermThemeName = 'dark' | 'light' | 'solarized-dark' | 'linux';

/** 深色主题（默认，和 App 的终端页配色一致）。 */
const DARK: ITheme = {
  background: '#0b0d11',
  foreground: '#cfd6df',
  cursor: '#69d48f',
  cursorAccent: '#0b0d11',
  selectionBackground: '#2b5cff66',
  black: '#1d232c',
  red: '#f08a8a',
  green: '#69d48f',
  yellow: '#f0c164',
  blue: '#7fa6ff',
  magenta: '#c792ea',
  cyan: '#89ddff',
  white: '#cfd6df',
  brightBlack: '#5b6472',
  brightRed: '#ff9e9e',
  brightGreen: '#8ee6a8',
  brightYellow: '#ffd479',
  brightBlue: '#9ecbff',
  brightMagenta: '#dcb2f5',
  brightCyan: '#b3ecff',
  brightWhite: '#ffffff',
};

/** 浅色主题。 */
const LIGHT: ITheme = {
  background: '#fbfbfd',
  foreground: '#24292f',
  cursor: '#0b66c3',
  cursorAccent: '#fbfbfd',
  selectionBackground: '#b6d7ff',
  black: '#24292f',
  red: '#b31d28',
  green: '#177245',
  yellow: '#9a6700',
  blue: '#0b66c3',
  magenta: '#8250df',
  cyan: '#1b7c83',
  white: '#6e7781',
  brightBlack: '#57606a',
  brightRed: '#cf222e',
  brightGreen: '#1a7f37',
  brightYellow: '#bf8700',
  brightBlue: '#0969da',
  brightMagenta: '#a475f9',
  brightCyan: '#3192aa',
  brightWhite: '#8c959f',
};

/** Solarized Dark（经典配色，长时间看不刺眼）。 */
const SOLARIZED_DARK: ITheme = {
  background: '#002b36',
  foreground: '#839496',
  cursor: '#93a1a1',
  cursorAccent: '#002b36',
  selectionBackground: '#073642',
  black: '#073642',
  red: '#dc322f',
  green: '#859900',
  yellow: '#b58900',
  blue: '#268bd2',
  magenta: '#d33682',
  cyan: '#2aa198',
  white: '#eee8d5',
  brightBlack: '#586e75',
  brightRed: '#cb4b16',
  brightGreen: '#586e75',
  brightYellow: '#657b83',
  brightBlue: '#839496',
  brightMagenta: '#6c71c4',
  brightCyan: '#93a1a1',
  brightWhite: '#fdf6e3',
};

/** 传统 Linux 控制台：纯黑底 + 高对比 ANSI 色。 */
const LINUX: ITheme = {
  background: '#000000',
  foreground: '#e5e5e5',
  cursor: '#ffffff',
  cursorAccent: '#000000',
  selectionBackground: '#444444',
  black: '#000000',
  red: '#cc0000',
  green: '#4e9a06',
  yellow: '#c4a000',
  blue: '#3465a4',
  magenta: '#75507b',
  cyan: '#06989a',
  white: '#d3d7cf',
  brightBlack: '#555753',
  brightRed: '#ef2929',
  brightGreen: '#8ae234',
  brightYellow: '#fce94f',
  brightBlue: '#729fcf',
  brightMagenta: '#ad7fa8',
  brightCyan: '#34e2e2',
  brightWhite: '#eeeeec',
};

/** 所有内置主题（可以按名字取，也可以直接传自定义 `ITheme`）。 */
export const XTERM_THEMES: Record<XtermThemeName, ITheme> = {
  dark: DARK,
  light: LIGHT,
  'solarized-dark': SOLARIZED_DARK,
  linux: LINUX,
};

/** 主题名 → ITheme；传对象则原样返回（浅拷贝，避免把内部常量改掉）。 */
export function resolveTheme(theme?: XtermThemeName | ITheme): ITheme {
  if (!theme) {
    return { ...DARK };
  }
  if (typeof theme === 'string') {
    return { ...(XTERM_THEMES[theme] ?? DARK) };
  }
  return { ...theme };
}
