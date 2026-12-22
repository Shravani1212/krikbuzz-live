import type { ConnectionStatus, MatchDto } from '../types';

interface HeroVideoBannerProps {
  match: MatchDto | null;
  status: ConnectionStatus;
}

/**
 * Slim translucent night-match broadcast strip. The stadium video now plays once
 * as a subtle full-viewport ambient background in AmbientStadiumVideo.
 */
export function HeroVideoBanner({ match, status }: HeroVideoBannerProps) {
  const teamA = match?.teamA ?? 'Royal Hawks';
  const teamB = match?.teamB ?? 'Storm Riders';

  return (
    <section aria-label="Match broadcast strip" className="w-full px-4 pt-2 md:px-6 lg:px-8">
      <div
        className="relative h-[68px] w-full overflow-hidden rounded-panel border border-line shadow-soft backdrop-blur-md sm:h-[82px] lg:h-[92px]"
        style={{
          background:
            'radial-gradient(ellipse 50% 95% at 14% 0%, rgba(30,107,255,0.48), transparent 65%), radial-gradient(ellipse 46% 95% at 86% 0%, rgba(184,243,43,0.32), transparent 65%), linear-gradient(110deg, rgba(7,13,29,0.82) 0%, rgba(15,27,56,0.68) 55%, rgba(7,13,29,0.82) 100%)',
        }}
      >
        <div className="flex h-full items-center justify-between gap-3 px-4 sm:px-6">
          <p className="kb-display truncate text-lg text-[#f4f7ff] sm:text-2xl lg:text-3xl">
            <span className="text-[#6ea2ff]">{teamA}</span>
            <span className="mx-2 text-[#a7b7db]">VS</span>
            <span className="text-[#ffc21a]">{teamB}</span>
          </p>
          <span className="kb-display shrink-0 rounded-md bg-[#b8f32b] px-2.5 py-0.5 text-xs text-[#0a0f1f] sm:text-sm">
            {status === 'live' ? 'ON AIR' : 'MATCH CENTRE'}
          </span>
        </div>
      </div>
    </section>
  );
}
