import assert from 'node:assert/strict';
import {
  computeActiveBatters,
  computeCurrentBowlerFigures,
  computeRunsPerOver,
  computeThisOver,
  computeWormData,
} from './matchStats.ts';

function makeBall(overrides) {
  return {
    type: 'ball',
    matchId: 'demo',
    gameNumber: 1,
    seq: 1,
    innings: 1,
    over: 0,
    ballInOver: 1,
    batter: 'Virat Kohli',
    bowler: 'Pat Cummins',
    runsBatter: 0,
    extras: 0,
    totalRuns: 0,
    extraType: 'NONE',
    legal: true,
    wicket: false,
    wicketType: null,
    commentary: null,
    scoreboard: null,
    createdTs: 0,
    serverTs: 0,
    createdAt: '',
    ...overrides,
  };
}

// Over 0: maiden (6 legal dot balls by Starc)
const maidenBalls = [1, 2, 3, 4, 5, 6].map((i) =>
  makeBall({ seq: i, over: 0, ballInOver: i, batter: 'Rohit Sharma', bowler: 'Mitchell Starc' })
);

// Over 1: wide + no-ball (1 bat + 1 extra) + 4 + 6 + W + 1 + 0 + 0 (by Cummins)
const over1 = [
  makeBall({ seq: 7, over: 1, ballInOver: 0, batter: 'Virat Kohli', bowler: 'Pat Cummins', extras: 1, totalRuns: 1, extraType: 'WIDE', legal: false }),
  makeBall({ seq: 8, over: 1, ballInOver: 0, batter: 'Virat Kohli', bowler: 'Pat Cummins', runsBatter: 1, extras: 1, totalRuns: 2, extraType: 'NO_BALL', legal: false }),
  makeBall({ seq: 9, over: 1, ballInOver: 1, batter: 'Virat Kohli', bowler: 'Pat Cummins', runsBatter: 4, totalRuns: 4 }),
  makeBall({ seq: 10, over: 1, ballInOver: 2, batter: 'Virat Kohli', bowler: 'Pat Cummins', runsBatter: 6, totalRuns: 6 }),
  makeBall({ seq: 11, over: 1, ballInOver: 3, batter: 'Rohit Sharma', bowler: 'Pat Cummins', wicket: true, wicketType: 'bowled' }),
  makeBall({ seq: 12, over: 1, ballInOver: 4, batter: 'Shubman Gill', bowler: 'Pat Cummins', runsBatter: 2, totalRuns: 2 }),
];

const innings1 = [...maidenBalls, ...over1];

// 1. Batters (legal balls only, dismissed batter excluded)
const batters = computeActiveBatters(innings1);
assert.equal(batters.length, 2);
assert.equal(batters[0].name, 'Shubman Gill');
assert.equal(batters[0].runs, 2);
assert.equal(batters[0].balls, 1);
assert.equal(batters[0].strikeRate, 200);
assert.equal(batters[1].name, 'Virat Kohli');
assert.equal(batters[1].runs, 11); // 1 (nb) + 4 + 6
assert.equal(batters[1].balls, 2); // legal balls only (excludes wide & no-ball)
assert.equal(batters[1].strikeRate, 550);

// 2. Maiden over check on Starc
const starc = computeCurrentBowlerFigures(maidenBalls);
assert.equal(starc.figures, '1.0-1-0-0');

// 3. Cummins figures (legal overs, extras included in runs conceded)
const cummins = computeCurrentBowlerFigures(innings1);
assert.equal(cummins.name, 'Pat Cummins');
assert.equal(cummins.figures, '0.4-0-15-1');

// 4. This Over separates legal slots from extras
const thisOver = computeThisOver(innings1);
assert.equal(thisOver.overNumber, 1);
assert.equal(thisOver.legalSlots.length, 4);
assert.equal(thisOver.extras.length, 2);
assert.equal(thisOver.runs, 15);
assert.equal(thisOver.wickets, 1);

// 5. Charts
const bars = computeRunsPerOver(innings1);
assert.deepEqual(bars, [
  { over: 0, runs: 0, wickets: 0 },
  { over: 1, runs: 15, wickets: 1 },
]);

const worm = computeWormData([
  ...innings1,
  makeBall({ seq: 13, innings: 2, over: 0, ballInOver: 1, batter: 'Travis Head', bowler: 'Jasprit Bumrah', runsBatter: 4, totalRuns: 4 }),
]);
assert.equal(worm.innings1Total, 15);
assert.equal(worm.innings2Total, 4);
assert.equal(worm.hasInnings2, true);
assert.deepEqual(worm.points, [
  { over: 0, innings1: 0, innings2: 4 },
  { over: 1, innings1: 15, innings2: undefined },
]);

console.log('ALL matchStats unit tests PASSED');
