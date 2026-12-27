(function (root) {
  'use strict';

  // Three rows keep all four neighbors of the center available. The spare
  // distance-two position is a fixed All Apps control, outside the ranking.
  const slots = Object.freeze([
    [1, 2], [0, 2], [1, 1], [1, 3], [2, 2],
    [0, 1], [0, 3], [1, 0], [1, 4], [2, 1],
  ].map(([row, col]) => Object.freeze({ row, col, distance: Math.abs(row - 1) + Math.abs(col - 2) })));

  function count(value) {
    return Number.isFinite(Number(value)) ? Math.max(0, Math.min(Number.MAX_SAFE_INTEGER, Math.floor(Number(value)))) : 0;
  }

  function plan(ids, counts, previous = []) {
    if (new Set(ids).size !== ids.length || ids.length > slots.length) throw new Error('This sketch supports up to ten unique favorites.');
    const old = new Map(previous.map(p => [p.id, p]));
    const original = new Map(ids.map((id, i) => [id, i]));
    const ranked = ids.slice().sort((a, b) => count(counts[b]) - count(counts[a])
      || (old.get(a)?.distance ?? 99) - (old.get(b)?.distance ?? 99)
      || original.get(a) - original.get(b));
    const result = [];
    let offset = 0;
    for (const distance of [0, 1, 2]) {
      const bandSlots = slots.filter(s => s.distance === distance);
      const members = ranked.slice(offset, offset + bandSlots.length);
      offset += bandSlots.length;
      const free = bandSlots.slice();
      const remaining = [];
      for (const id of members) {
        const before = old.get(id);
        const at = free.findIndex(s => before && s.row === before.row && s.col === before.col);
        if (at === -1) remaining.push(id);
        else result.push({ id, ...free.splice(at, 1)[0], count: count(counts[id]) });
      }
      for (const id of remaining) {
        const before = old.get(id);
        // Equal-cost positions retain as much spatial familiarity as possible.
        let best = 0;
        if (before) for (let i = 1; i < free.length; i++) {
          const cost = s => Math.abs(s.row - before.row) + Math.abs(s.col - before.col);
          if (cost(free[i]) < cost(free[best])) best = i;
        }
        result.push({ id, ...free.splice(best, 1)[0], count: count(counts[id]) });
      }
    }
    return Object.freeze(result.map(p => Object.freeze(p)));
  }

  function neighbor(placements, id, direction) {
    const from = placements.find(p => p.id === id);
    if (!from) return id;
    const [dr, dc] = { up: [-1, 0], down: [1, 0], left: [0, -1], right: [0, 1] }[direction];
    const candidates = placements.filter(p => p.id !== id && (dr
      ? p.col === from.col && (p.row - from.row) * dr > 0
      : p.row === from.row && (p.col - from.col) * dc > 0));
    candidates.sort((a, b) => Math.abs(a.row - from.row) + Math.abs(a.col - from.col)
      - Math.abs(b.row - from.row) - Math.abs(b.col - from.col));
    return candidates[0]?.id ?? id;
  }

  class Session {
    constructor(ids, counts = {}) {
      this.ids = Object.freeze(ids.slice());
      this.counts = Object.fromEntries(ids.map(id => [id, count(counts[id])]));
      this.visible = false;
      this.published = plan(ids, this.counts);
    }
    setCount(id, value) {
      if (!this.ids.includes(id)) throw new Error('Unknown favorite');
      this.counts[id] = count(value);
    }
    recordOpen(id) { this.setCount(id, this.counts[id] + 1); }
    publish() {
      if (this.visible) throw new Error('Cannot replace a visible Home snapshot');
      this.published = plan(this.ids, this.counts, this.published);
      return this.published;
    }
    hide() { this.visible = false; return this.publish(); }
    show() {
      // Home pressed while already visible only recenters the current snapshot.
      if (!this.visible) this.publish();
      this.visible = true;
      return this.published;
    }
    centerId() { return this.published.find(p => p.distance === 0)?.id; }
  }

  const api = Object.freeze({ slots, plan, neighbor, Session });
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.SirseanPopularity = api;
})(globalThis);
