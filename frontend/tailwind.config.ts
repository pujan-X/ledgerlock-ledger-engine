import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  darkMode: 'class',
  theme: {
    extend: {
      fontFamily: {
        serif: ['"Source Serif 4"', 'Georgia', 'Cambria', 'serif'],
        sans: ['Inter', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"JetBrains Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      colors: {
        ink: {
          DEFAULT: '#0B1B2B',
          hover: '#132B42',
          active: '#07131F',
          muted: '#4A5564',
        },
        paper: {
          DEFAULT: '#F6F3EC',
          card: '#FFFFFF',
          subtle: '#EEEAE0',
          border: '#DED8CB',
          hairline: '#EAE5DA',
        },
        brass: {
          DEFAULT: '#B7791F',
          ink: '#8F5B12',
          soft: '#FDF6E9',
          dark: '#D69E2E',
        },
        balanced: {
          DEFAULT: '#166534',
          soft: '#EDF7F0',
        },
        danger: {
          DEFAULT: '#991B1B',
          soft: '#FEF2F2',
        },
        night: {
          DEFAULT: '#121519',
          surface: '#181C22',
          elevated: '#20252E',
          border: '#2B313C',
          ink: '#F1EDE4',
          muted: '#9CA4B0',
        },
      },
      boxShadow: {
        ledger: '0 1px 2px rgba(11, 27, 43, 0.05)',
        popover: '0 4px 12px rgba(11, 27, 43, 0.08)',
      },
    },
  },
  plugins: [],
} satisfies Config;
