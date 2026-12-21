import type { BallDto } from '../types';
import { computeRunsPerOver, computeWormData } from '../utils/matchStats';

const BAR_COLORS = [
  'var(--accent-magenta)',
  'var(--accent-purple)',
  'var(--accent-indigo)',
  'var(--accent-blue)',
  'var(--accent-teal)',
  'var(--accent-green)',
];

export function MatchCharts({
  gameBalls,
  currentInnings,
}: {
  gameBalls: BallDto[];
  currentInnings: number;
}) {
  const inningsBalls = gameBalls.filter((b) => b.innings === currentInnings);
  const bars = computeRunsPerOver(inningsBalls);
  const worm = computeWormData(gameBalls);

  if (bars.length === 0) return null;

  // Bar chart layout
  const barChartH = 148;
  const barPadTop = 26;
  const barPadBottom = 24;
  const barPadLeft = 28;
  const barPlotH = barChartH - barPadTop - barPadBottom;
  const maxOverRuns = Math.max(12, ...bars.map((b) => b.runs));
  const barSlotW = Math.max(28, Math.min(44, Math.floor(320 / Math.max(1, bars.length))));
  const barChartW = Math.max(300, barPadLeft + bars.length * barSlotW + 12);

  // Worm chart layout
  const wormW = 360;
  const wormH = 156;
  const wLeft = 34;
  const wRight = 14;
  const wTop = 16;
  const wBottom = 26;
  const wPlotW = wormW - wLeft - wRight;
  const wPlotH = wormH - wTop - wBottom;
  const maxOverIdx = Math.max(1, ...worm.points.map((p) => p.over));
  const targetVal = worm.hasInnings2 ? worm.innings1Total + 1 : 0;
  const maxWormRuns = Math.max(
    12,
    worm.innings1Total,
    worm.innings2Total,
    targetVal
  );

  const xForOver = (ov: number) =>
    wLeft + (worm.points.length <= 1 ? wPlotW / 2 : (ov / maxOverIdx) * wPlotW);
  const yForRuns = (runs: number) => wTop + wPlotH - (runs / maxWormRuns) * wPlotH;

  const inn1Path = worm.points
    .filter((p) => p.innings1 !== undefined)
    .map((p, i) => `${i === 0 ? 'M' : 'L'} ${xForOver(p.over).toFixed(1)} ${yForRuns(p.innings1!).toFixed(1)}`)
    .join(' ');
  const inn2Path = worm.points
    .filter((p) => p.innings2 !== undefined)
    .map((p, i) => `${i === 0 ? 'M' : 'L'} ${xForOver(p.over).toFixed(1)} ${yForRuns(p.innings2!).toFixed(1)}`)
    .join(' ');

  return (
    <section aria-label="Match charts" className="grid w-full min-w-0 grid-cols-1 gap-4">
      {/* Runs per over bar chart */}
      <div className="kb-card w-full min-w-0 overflow-hidden rounded-card p-4">
        <div className="mb-2 flex items-center justify-between gap-2">
          <h3 className="text-xs font-extrabold uppercase tracking-wider text-fg">
            Runs per Over (Inn {currentInnings})
          </h3>
          <span className="inline-flex items-center gap-1 text-[10px] font-bold text-[var(--accent-red)]">
            <span className="inline-block h-2 w-2 rounded-full bg-[var(--accent-red)]" aria-hidden="true" />
            Wicket
          </span>
        </div>

        <div className="w-full overflow-x-auto">
          <svg
            viewBox={`0 0 ${barChartW} ${barChartH}`}
            className="h-[145px] w-full"
            role="img"
            aria-label={`Runs per over bar chart for innings ${currentInnings}`}
          >
            {/* Grid baseline & mid line */}
            <line x1={barPadLeft} y1={barPadTop + barPlotH} x2={barChartW - 6} y2={barPadTop + barPlotH} stroke="var(--border)" strokeWidth="1" />
            <line x1={barPadLeft} y1={barPadTop + barPlotH / 2} x2={barChartW - 6} y2={barPadTop + barPlotH / 2} stroke="var(--border)" strokeWidth="1" strokeDasharray="3 4" />
            <text x={barPadLeft - 5} y={barPadTop + 4} textAnchor="end" fill="var(--muted)" fontSize="9" fontWeight="600">
              {maxOverRuns}
            </text>
            <text x={barPadLeft - 5} y={barPadTop + barPlotH} textAnchor="end" fill="var(--muted)" fontSize="9" fontWeight="600">
              0
            </text>

            {bars.map((b, i) => {
              const barW = Math.max(12, barSlotW - 10);
              const x = barPadLeft + i * barSlotW + (barSlotW - barW) / 2;
              const h = b.runs > 0 ? Math.max(6, (b.runs / maxOverRuns) * barPlotH) : 2;
              const y = barPadTop + barPlotH - h;
              const color = BAR_COLORS[i % BAR_COLORS.length];
              return (
                <g key={b.over}>
                  <rect x={x} y={y} width={barW} height={h} rx="4" fill={color} />
                  <text
                    x={x + barW / 2}
                    y={y - 4}
                    textAnchor="middle"
                    fill="var(--text)"
                    fontSize="9"
                    fontWeight="700"
                  >
                    {b.runs}
                  </text>
                  {b.wickets > 0 && (
                    <g>
                      <circle cx={x + barW / 2} cy={Math.max(8, y - 16)} r="6.5" fill="var(--accent-red-strong)" />
                      <text
                        x={x + barW / 2}
                        y={Math.max(11, y - 13)}
                        textAnchor="middle"
                        fill="#ffffff"
                        fontSize="7.5"
                        fontWeight="800"
                      >
                        {b.wickets > 1 ? `${b.wickets}W` : 'W'}
                      </text>
                    </g>
                  )}
                  <text
                    x={x + barW / 2}
                    y={barChartH - 7}
                    textAnchor="middle"
                    fill="var(--muted)"
                    fontSize="9"
                    fontWeight="600"
                  >
                    {b.over}
                  </text>
                </g>
              );
            })}
          </svg>
        </div>
      </div>

      {/* Cumulative Worm chart */}
      <div className="kb-card w-full min-w-0 overflow-hidden rounded-card p-4">
        <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
          <h3 className="text-xs font-extrabold uppercase tracking-wider text-fg">
            Cumulative Worm
          </h3>
          <div className="flex items-center gap-2.5 text-[10px] font-bold text-muted">
            <span className="inline-flex items-center gap-1">
              <span className="inline-block h-2 w-2 rounded-full bg-[var(--accent-indigo)]" aria-hidden="true" />
              Inn 1
            </span>
            {worm.hasInnings2 && (
              <>
                <span className="inline-flex items-center gap-1">
                  <span className="inline-block h-2 w-2 rounded-full bg-[var(--accent-green)]" aria-hidden="true" />
                  Inn 2
                </span>
                <span className="inline-flex items-center gap-1">
                  <span className="inline-block h-0.5 w-3 bg-[var(--accent-magenta)]" aria-hidden="true" />
                  Target {targetVal}
                </span>
              </>
            )}
          </div>
        </div>

        <svg
          viewBox={`0 0 ${wormW} ${wormH}`}
          className="h-[150px] w-full"
          role="img"
          aria-label="Cumulative runs worm chart"
        >
          <line x1={wLeft} y1={wTop + wPlotH} x2={wormW - wRight} y2={wTop + wPlotH} stroke="var(--border)" strokeWidth="1" />
          <line x1={wLeft} y1={wTop} x2={wLeft} y2={wTop + wPlotH} stroke="var(--border)" strokeWidth="1" />
          <text x={wLeft - 5} y={wTop + 4} textAnchor="end" fill="var(--muted)" fontSize="9" fontWeight="600">
            {maxWormRuns}
          </text>
          <text x={wLeft - 5} y={wTop + wPlotH} textAnchor="end" fill="var(--muted)" fontSize="9" fontWeight="600">
            0
          </text>

          {worm.hasInnings2 && targetVal > 0 && (
            <line
              x1={wLeft}
              y1={yForRuns(targetVal)}
              x2={wormW - wRight}
              y2={yForRuns(targetVal)}
              stroke="var(--accent-magenta)"
              strokeWidth="1.5"
              strokeDasharray="5 4"
            />
          )}

          {inn1Path && (
            <path d={inn1Path} fill="none" stroke="var(--accent-indigo)" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
          )}
          {inn2Path && (
            <path d={inn2Path} fill="none" stroke="var(--accent-green)" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />
          )}

          {worm.points.map((p) => (
            <g key={p.over}>
              {p.innings1 !== undefined && (
                <circle cx={xForOver(p.over)} cy={yForRuns(p.innings1)} r="3.2" fill="var(--accent-indigo)" />
              )}
              {p.innings2 !== undefined && (
                <circle cx={xForOver(p.over)} cy={yForRuns(p.innings2)} r="3.2" fill="var(--accent-green)" />
              )}
            </g>
          ))}

          {worm.points.length > 0 && (
            <>
              <text x={xForOver(worm.points[0].over)} y={wormH - 8} textAnchor="middle" fill="var(--muted)" fontSize="9" fontWeight="600">
                Ov {worm.points[0].over}
              </text>
              {worm.points.length > 1 && (
                <text x={xForOver(worm.points[worm.points.length - 1].over)} y={wormH - 8} textAnchor="middle" fill="var(--muted)" fontSize="9" fontWeight="600">
                  Ov {worm.points[worm.points.length - 1].over}
                </text>
              )}
            </>
          )}
        </svg>
      </div>
    </section>
  );
}
