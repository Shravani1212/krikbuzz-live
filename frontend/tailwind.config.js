/** @type {import('tailwindcss').Config} */
export default {
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      fontFamily: {
        sans: ['"Plus Jakarta Sans"', 'Inter', 'ui-sans-serif', 'system-ui', 'sans-serif'],
      },
      colors: {
        bgStart: 'var(--bg-start)',
        bgEnd: 'var(--bg-end)',
        card: 'var(--card)',
        cardSubtle: 'var(--card-subtle)',
        fg: 'var(--text)',
        muted: 'var(--muted)',
        line: 'var(--border)',
        primaryFrom: 'var(--primary-from)',
        primaryTo: 'var(--primary-to)',
        primaryText: 'var(--primary-text)',
        accent: {
          magenta: 'var(--accent-magenta)',
          purple: 'var(--accent-purple)',
          indigo: 'var(--accent-indigo)',
          blue: 'var(--accent-blue)',
          teal: 'var(--accent-teal)',
          green: 'var(--accent-green)',
          amber: 'var(--accent-amber)',
          red: 'var(--accent-red)',
        },
      },
      borderRadius: {
        card: '20px',
        panel: '24px',
      },
      boxShadow: {
        card: 'var(--shadow-card)',
        soft: 'var(--shadow-soft)',
        glowGreen: '0 0 18px rgba(77, 159, 47, 0.55)',
      },
      keyframes: {
        ballIn: {
          '0%': { opacity: '0', transform: 'translateY(-8px) scale(0.985)' },
          '100%': { opacity: '1', transform: 'translateY(0) scale(1)' },
        },
        boundaryGlow: {
          '0%': { boxShadow: '0 0 0 0 rgba(77, 159, 47, 0.55)' },
          '100%': { boxShadow: '0 0 0 14px rgba(77, 159, 47, 0)' },
        },
        fourGlow: {
          '0%': { boxShadow: '0 0 0 0 rgba(14, 143, 166, 0.5)' },
          '100%': { boxShadow: '0 0 0 12px rgba(14, 143, 166, 0)' },
        },
        wicketFlash: {
          '0%, 100%': { backgroundColor: 'var(--card)' },
          '25%, 65%': { backgroundColor: 'var(--wicket-flash-bg)' },
        },
      },
      animation: {
        ballIn: 'ballIn 260ms ease-out',
        boundaryGlow: 'boundaryGlow 750ms ease-out',
        fourGlow: 'fourGlow 700ms ease-out',
        wicketFlash: 'wicketFlash 700ms ease-out',
      },
    },
  },
  plugins: [],
};
