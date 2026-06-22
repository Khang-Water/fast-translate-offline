#!/usr/bin/env python3
"""Build a static TTS benchmark audio review page."""

from __future__ import annotations

import argparse
import csv
import html
import json
from pathlib import Path


def audio_file(row: dict[str, str]) -> str:
    return f"audio/{row['language'].lower()}_{row['text_id']}.wav"


def read_rows(path: Path) -> list[dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    for row in rows:
        row["audio_file"] = audio_file(row)
    return rows


def build_html(rows: list[dict[str, str]], title: str) -> str:
    payload = json.dumps(rows, ensure_ascii=False)
    safe_title = html.escape(title)
    return f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{safe_title}</title>
  <style>
    :root {{
      --ink: #18201c;
      --muted: #62706a;
      --line: #d7dfda;
      --paper: #f6f4ed;
      --panel: #fffdf7;
      --leaf: #256d53;
      --clay: #b4573f;
      --sun: #e5b84f;
      --sky: #dcecf0;
    }}
    * {{ box-sizing: border-box; }}
    body {{
      margin: 0;
      color: var(--ink);
      font-family: Georgia, "Times New Roman", serif;
      background:
        linear-gradient(135deg, rgba(220,236,240,.9), rgba(246,244,237,.95) 36%, rgba(255,253,247,.98)),
        repeating-linear-gradient(90deg, rgba(24,32,28,.035) 0 1px, transparent 1px 28px);
    }}
    .shell {{
      min-height: 100vh;
      display: grid;
      grid-template-columns: minmax(320px, 460px) 1fr;
      gap: 0;
    }}
    aside {{
      position: sticky;
      top: 0;
      height: 100vh;
      padding: 28px;
      border-right: 1px solid var(--line);
      background: rgba(255,253,247,.88);
      backdrop-filter: blur(12px);
      overflow: auto;
    }}
    main {{
      padding: 24px;
      overflow: auto;
    }}
    h1 {{
      margin: 0 0 18px;
      font-size: clamp(30px, 5vw, 56px);
      line-height: .94;
      letter-spacing: 0;
    }}
    .meta {{
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 10px;
      margin: 18px 0;
    }}
    .metric {{
      border: 1px solid var(--line);
      border-radius: 8px;
      padding: 12px;
      background: var(--panel);
    }}
    .metric b {{
      display: block;
      font: 700 21px/1.1 Georgia, "Times New Roman", serif;
    }}
    .metric span {{
      color: var(--muted);
      font: 12px/1.4 Consolas, "Liberation Mono", monospace;
      text-transform: uppercase;
    }}
    audio {{
      width: 100%;
      margin: 12px 0 18px;
      accent-color: var(--leaf);
    }}
    .text {{
      margin: 16px 0;
      font-size: 22px;
      line-height: 1.32;
    }}
    .sub {{
      color: var(--muted);
      font: 13px/1.5 Consolas, "Liberation Mono", monospace;
      word-break: break-word;
    }}
    .summary {{
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 10px;
      margin: 0 0 18px;
    }}
    .toolbar {{
      display: grid;
      grid-template-columns: 1fr 110px 150px 150px;
      gap: 10px;
      margin-bottom: 14px;
    }}
    input, select {{
      width: 100%;
      border: 1px solid var(--line);
      border-radius: 8px;
      padding: 11px 12px;
      background: var(--panel);
      color: var(--ink);
      font: 14px/1.2 Consolas, "Liberation Mono", monospace;
    }}
    table {{
      width: 100%;
      border-collapse: collapse;
      background: rgba(255,253,247,.78);
      border: 1px solid var(--line);
    }}
    th, td {{
      padding: 10px 11px;
      border-bottom: 1px solid var(--line);
      vertical-align: top;
      text-align: left;
    }}
    th {{
      position: sticky;
      top: 0;
      background: #eef4ee;
      font: 12px/1.2 Consolas, "Liberation Mono", monospace;
      text-transform: uppercase;
      color: #30443b;
      z-index: 2;
    }}
    td {{
      font: 13px/1.35 Consolas, "Liberation Mono", monospace;
    }}
    td.text-cell {{
      font-family: Georgia, "Times New Roman", serif;
      font-size: 16px;
      line-height: 1.3;
      min-width: 320px;
    }}
    tr {{
      cursor: pointer;
    }}
    tr:hover {{
      background: rgba(229,184,79,.16);
    }}
    tr.active {{
      background: rgba(37,109,83,.14);
      box-shadow: inset 4px 0 0 var(--leaf);
    }}
    .pill {{
      display: inline-block;
      padding: 3px 7px;
      border-radius: 999px;
      background: var(--sky);
      color: #24434b;
      white-space: nowrap;
    }}
    .score-high {{ color: var(--leaf); font-weight: 700; }}
    .score-low {{ color: var(--clay); font-weight: 700; }}
    @media (max-width: 900px) {{
      .shell {{ grid-template-columns: 1fr; }}
      aside {{ position: relative; height: auto; border-right: 0; border-bottom: 1px solid var(--line); }}
      .toolbar {{ grid-template-columns: 1fr 1fr; }}
      main {{ padding: 12px; }}
    }}
  </style>
</head>
<body>
  <div class="shell">
    <aside>
      <h1>TTS Bench</h1>
      <div class="sub" id="currentId"></div>
      <audio id="player" controls preload="metadata"></audio>
      <div class="text" id="currentText"></div>
      <div class="summary">
        <div class="metric"><b id="avgAll">-</b><span>UTMOS all</span></div>
        <div class="metric"><b id="avgEn">-</b><span>UTMOS EN</span></div>
        <div class="metric"><b id="avgVi">-</b><span>UTMOS VI</span></div>
      </div>
      <div class="meta">
        <div class="metric"><b id="utmos">-</b><span>UTMOS</span></div>
        <div class="metric"><b id="rtf">-</b><span>RTF</span></div>
        <div class="metric"><b id="ttfa">-</b><span>TTFA ms</span></div>
        <div class="metric"><b id="synth">-</b><span>Synth ms</span></div>
        <div class="metric"><b id="audioMs">-</b><span>Audio ms</span></div>
        <div class="metric"><b id="throughput">-</b><span>Chars/s</span></div>
      </div>
      <div class="sub" id="audioPath"></div>
    </aside>
    <main>
      <div class="toolbar">
        <input id="search" type="search" placeholder="Search text_id, domain, text">
        <select id="language">
          <option value="ALL">ALL</option>
          <option value="EN">EN</option>
          <option value="VI">VI</option>
        </select>
        <select id="domain"></select>
        <select id="sort">
          <option value="index">Corpus order</option>
          <option value="utmos_desc">UTMOS high</option>
          <option value="utmos_asc">UTMOS low</option>
          <option value="rtf_desc">RTF high</option>
          <option value="ttfa_desc">TTFA high</option>
        </select>
      </div>
      <table>
        <thead>
          <tr>
            <th>ID</th>
            <th>Lang</th>
            <th>Domain</th>
            <th>Text</th>
            <th>UTMOS</th>
            <th>RTF</th>
            <th>TTFA</th>
            <th>Audio</th>
          </tr>
        </thead>
        <tbody id="rows"></tbody>
      </table>
    </main>
  </div>
  <script>
    const DATA = {payload};
    DATA.forEach((row, index) => row.index = index);

    const els = {{
      player: document.getElementById('player'),
      currentId: document.getElementById('currentId'),
      currentText: document.getElementById('currentText'),
      utmos: document.getElementById('utmos'),
      rtf: document.getElementById('rtf'),
      ttfa: document.getElementById('ttfa'),
      synth: document.getElementById('synth'),
      audioMs: document.getElementById('audioMs'),
      throughput: document.getElementById('throughput'),
      avgAll: document.getElementById('avgAll'),
      avgEn: document.getElementById('avgEn'),
      avgVi: document.getElementById('avgVi'),
      audioPath: document.getElementById('audioPath'),
      search: document.getElementById('search'),
      language: document.getElementById('language'),
      domain: document.getElementById('domain'),
      sort: document.getElementById('sort'),
      rows: document.getElementById('rows'),
    }};

    const domains = ['ALL', ...Array.from(new Set(DATA.map(row => row.domain))).sort()];
    els.domain.innerHTML = domains.map(domain => `<option value="${{domain}}">${{domain}}</option>`).join('');

    function meanUtmos(rows) {{
      const values = rows.map(row => Number(row.utmos_score)).filter(Number.isFinite);
      if (!values.length) return '-';
      return (values.reduce((sum, value) => sum + value, 0) / values.length).toFixed(3);
    }}

    els.avgAll.textContent = meanUtmos(DATA);
    els.avgEn.textContent = meanUtmos(DATA.filter(row => row.language === 'EN'));
    els.avgVi.textContent = meanUtmos(DATA.filter(row => row.language === 'VI'));

    function number(row, key) {{
      const value = Number(row[key]);
      return Number.isFinite(value) ? value : -Infinity;
    }}

    function filteredRows() {{
      const query = els.search.value.trim().toLowerCase();
      let rows = DATA.filter(row => {{
        const langOk = els.language.value === 'ALL' || row.language === els.language.value;
        const domainOk = els.domain.value === 'ALL' || row.domain === els.domain.value;
        const queryOk = !query || `${{row.text_id}} ${{row.domain}} ${{row.text}}`.toLowerCase().includes(query);
        return langOk && domainOk && queryOk;
      }});
      const sort = els.sort.value;
      rows = [...rows].sort((a, b) => {{
        if (sort === 'utmos_desc') return number(b, 'utmos_score') - number(a, 'utmos_score');
        if (sort === 'utmos_asc') return number(a, 'utmos_score') - number(b, 'utmos_score');
        if (sort === 'rtf_desc') return number(b, 'rtf') - number(a, 'rtf');
        if (sort === 'ttfa_desc') return number(b, 'ttfa_ms') - number(a, 'ttfa_ms');
        return a.index - b.index;
      }});
      return rows;
    }}

    function scoreClass(score) {{
      const value = Number(score);
      if (value >= 4) return 'score-high';
      if (value < 2.5) return 'score-low';
      return '';
    }}

    function render() {{
      const rows = filteredRows();
      els.rows.innerHTML = rows.map(row => `
        <tr data-index="${{row.index}}">
          <td>${{row.text_id}}</td>
          <td><span class="pill">${{row.language}}</span></td>
          <td>${{row.domain}}</td>
          <td class="text-cell">${{row.text}}</td>
          <td class="${{scoreClass(row.utmos_score)}}">${{row.utmos_score || '-'}}</td>
          <td>${{row.rtf || '-'}}</td>
          <td>${{row.ttfa_ms || '-'}}</td>
          <td>${{row.audio_ms || '-'}}</td>
        </tr>
      `).join('');
      els.rows.querySelectorAll('tr').forEach(tr => {{
        tr.addEventListener('click', () => selectRow(DATA[Number(tr.dataset.index)], true));
      }});
      if (rows.length) selectRow(rows[0], false);
    }}

    function selectRow(row, play) {{
      els.rows.querySelectorAll('tr').forEach(tr => tr.classList.toggle('active', Number(tr.dataset.index) === row.index));
      els.currentId.textContent = `${{row.text_id}} · ${{row.language}} · ${{row.domain}} · ${{row.length_class}}`;
      els.currentText.textContent = row.text;
      els.utmos.textContent = row.utmos_score || '-';
      els.rtf.textContent = row.rtf || '-';
      els.ttfa.textContent = row.ttfa_ms || '-';
      els.synth.textContent = row.synthesis_ms || '-';
      els.audioMs.textContent = row.audio_ms || '-';
      els.throughput.textContent = row.throughput_chars_per_sec || '-';
      els.audioPath.textContent = row.audio_file;
      els.player.src = row.audio_file;
      if (play) els.player.play().catch(() => {{}});
    }}

    [els.search, els.language, els.domain, els.sort].forEach(el => el.addEventListener('input', render));
    render();
  </script>
</body>
</html>
"""


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--results", type=Path, default=Path("benchmark/results/tts_results_utmos.csv"))
    parser.add_argument("--out", type=Path, default=Path("benchmark/results/tts_benchmark_viewer.html"))
    parser.add_argument("--title", default="TTS Benchmark Viewer")
    args = parser.parse_args()
    rows = read_rows(args.results)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(build_html(rows, args.title), encoding="utf-8")
    print(f"Wrote {len(rows)} rows to {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
