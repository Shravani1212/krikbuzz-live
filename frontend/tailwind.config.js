/** @type {import('tailwindcss').Config} */
export default {
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      fontFamily: {
        sans: ['Barlow', 'ui-sans-serif', 'system-ui', 'sans-serif'],
        display: ['"Barlow Condensed"', 'Barlow', 'ui-sans-serif', 'system-ui', 'sans-serif'],
      },
      colors: {
        bgStart: 'var(--bg-start)',
        bgEnd: 'var(--bg-end)',
        card: 'var(--card)',
        cardSubtle: 'var(--card-subtle)',
        fg: 'var(--text)',
        muted: 'var(--muted)',
        line: 'var(--border)',
        lime: 'var(--lime)',
        limeText: 'var(--lime-text)',
        primaryFrom: 'var(--primary-from)',
        primaryTo: 'var(--primary-to)',
        primaryText: 'var(--primary-text)',
        teamA: 'var(--team-a)',
        teamB: 'var(--team-b)',
        accent: {
          lime: 'var(--lime)',
          orange: 'var(--orange)',
          magenta: 'var(--magenta)',
          indigo: 'var(--accent-indigo)',
          blue: 'var(--accent-blue)',
          teal: 'var(--accent-teal)',
          green: 'var(--accent-green)',
          amber: 'var(--accent-amber)',
          red: 'var(--red)',
          purple: 'var(--accent-purple)',
        },
      },
      borderRadius: {
        card: '14px',
        panel: '18px',
      },
      boxShadow: {
        card: 'var(--shadow-card)',
        soft: 'var(--shadow-soft)',
        glowGreen: '0 0 18px rgba(184, 243, 43, 0.45)',
        glowOrange: '0 0 18px rgba(255, 122, 26, 0.45)',
        glowMagenta: '0 0 18px rgba(225, 29, 143, 0.5)',
        glowRed: '0 0 18px rgba(255, 59, 59, 0.5)',
      },
      keyframes: {
        ballIn: {
          '0%': { opacity: '0', transform: 'translate3d(0, -6px, 0)' },
          '100%': { opacity: '1', transform: 'translate3d(0, 0, 0)' },
        },
        boundaryGlow: {
          '0%': { opacity: '0.75', transform: 'scale(0.99)' },
          '100%': { opacity: '1', transform: 'scale(1)' },
        },
        fourGlow: {
          '0%': { opacity: '0.75', transform: 'scale(0.99)' },
          '100%': { opacity: '1', transform: 'scale(1)' },
        },
        wicketFlash: {
          '0%, 100%': { opacity: '1' },
          '30%, 60%': { opacity: '0.82' },
        },
      },
      animation: {
        ballIn: 'ballIn 200ms cubic-bezier(0.22, 1, 0.36, 1)',
        boundaryGlow: 'boundaryGlow 300ms ease-out',
        fourGlow: 'fourGlow 280ms ease-out',
        wicketFlash: 'wicketFlash 420ms ease-out',
      },
    },
  },
  plugins: [],
};
