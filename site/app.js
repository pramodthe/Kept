/* Kept product page: small, dependency-free behaviours. Nothing here talks to the network. */
(function () {
  "use strict";

  var doc = document;
  var root = doc.documentElement;
  root.classList.add("js");

  /* ---------- Nav: a solid bar once the page scrolls ---------- */
  var nav = doc.getElementById("nav");
  function onScroll() {
    if (nav) nav.classList.toggle("is-scrolled", window.scrollY > 8);
  }
  window.addEventListener("scroll", onScroll, { passive: true });
  onScroll();

  /* ---------- How it works: one step at a time on wide screens ---------- */
  var steps = Array.prototype.slice.call(doc.querySelectorAll("#steps .step"));
  function activate(index) {
    steps.forEach(function (step, i) {
      var on = i === index;
      step.classList.toggle("is-active", on);
      var btn = step.querySelector(".step-btn");
      if (btn) btn.setAttribute("aria-expanded", on ? "true" : "false");
    });
  }
  steps.forEach(function (step, i) {
    var btn = step.querySelector(".step-btn");
    if (btn) btn.addEventListener("click", function () { activate(i); });
  });

  /* ---------- Tooltips for chart marks ---------- */
  var tip = doc.getElementById("tip");
  var tipOwner = null;
  var lastPointer = "";

  function placeTip(x, y) {
    var pad = 12;
    var w = tip.offsetWidth;
    var h = tip.offsetHeight;
    var left = Math.min(Math.max(pad, x - w / 2), window.innerWidth - w - pad);
    var top = y - h - 14;
    if (top < pad) top = y + 18;
    tip.style.transform = "translate(" + Math.round(left) + "px," + Math.round(top) + "px)";
  }
  function showTip(el, x, y) {
    var text = el.getAttribute("data-tip");
    if (!text) return;
    tip.textContent = text;
    tip.hidden = false;
    tipOwner = el;
    if (x === undefined) {
      var r = el.getBoundingClientRect();
      x = r.left + r.width / 2;
      y = r.top;
    }
    placeTip(x, y);
  }
  function hideTip() {
    tip.hidden = true;
    tipOwner = null;
  }
  function bindTip(el) {
    el.addEventListener("pointerenter", function (e) {
      if (e.pointerType !== "touch") showTip(el, e.clientX, e.clientY);
    });
    el.addEventListener("pointermove", function (e) {
      if (e.pointerType !== "touch" && tipOwner === el) placeTip(e.clientX, e.clientY);
    });
    el.addEventListener("pointerleave", function (e) {
      if (e.pointerType !== "touch" && tipOwner === el) hideTip();
    });
    el.addEventListener("pointerdown", function (e) { lastPointer = e.pointerType; });
    el.addEventListener("click", function (e) {
      // Taps toggle the value on touch screens; a mouse already sees it on hover.
      if (lastPointer === "mouse") return;
      if (tipOwner === el && !tip.hidden) { hideTip(); return; }
      showTip(el, e.clientX || undefined, e.clientY || undefined);
    });
    el.addEventListener("focus", function () {
      // Only for keyboard focus: a tap focuses too, and the click above handles it.
      var keyboard = true;
      try { keyboard = el.matches(":focus-visible"); } catch (err) { keyboard = lastPointer === ""; }
      if (keyboard) showTip(el);
    });
    el.addEventListener("blur", function () { if (tipOwner === el) hideTip(); });
  }
  if (tip) {
    Array.prototype.forEach.call(doc.querySelectorAll("[data-tip]"), bindTip);
    window.addEventListener("scroll", function () { if (tipOwner) hideTip(); }, { passive: true });
    doc.addEventListener("keydown", function (e) { if (e.key === "Escape") hideTip(); });
    doc.addEventListener("pointerdown", function (e) {
      if (tipOwner && !tipOwner.contains(e.target)) hideTip();
    });
  }

  /* ---------- 0 of 62: one square per cloud request ---------- */
  var dots = doc.getElementById("dots");
  if (dots) {
    var frag = doc.createDocumentFragment();
    for (var d = 1; d <= 62; d++) {
      var sq = doc.createElement("span");
      sq.className = "dot";
      sq.setAttribute("data-tip", "Request " + d + " of 62: names as tokens, no health words");
      frag.appendChild(sq);
      if (tip) bindTip(sq);
    }
    dots.appendChild(frag);
  }

  /* ---------- Demo video: frame it by its shape ---------- */
  var video = doc.querySelector("#video-frame video");
  if (video) {
    var fit = function () {
      if (video.videoWidth && video.videoHeight) {
        doc.getElementById("video-frame").classList.toggle("is-wide", video.videoWidth > video.videoHeight);
      }
    };
    video.addEventListener("loadedmetadata", fit);
    if (video.readyState >= 1) fit();
  }

  /* ---------- The sealing demo ----------
     A simplified copy of CloudPayload.seal(): known names (and their distinctive parts) become one token per
     name, phone numbers and emails become tokens, other capitalised words after the start of a sentence are
     treated as spotted names, and any line with a health word is left out. Runs only in this page. */

  var KIND_PREFIX = { person: "PERSON", place: "PLACE", org: "ORG", name: "NAME", phone: "PHONE", email: "EMAIL" };
  var KIND_LABEL = { person: "person", place: "place", org: "organisation" };

  var known = [
    ["Anna", "person"], ["Lisbon", "place"], ["Hotel Avenida", "place"], ["Priya", "person"],
    ["Maya Hart", "person"], ["Tom", "person"], ["Aunt Carol", "person"], ["Leeds", "place"],
    ["Brighton", "place"], ["Hove", "place"], ["Northlight", "org"], ["Halcyon", "org"]
  ];

  // The app's health word list (core/privacy/HealthWords.kt).
  var HEALTH = new RegExp(
    "\\b(allerg\\w*|diagnos\\w*|symptom\\w*|seizure\\w*|epilep\\w*|medication\\w*|medicine\\w*|tablets?|pills?|capsules?|dose\\w*|dosage|" +
    "prescri\\w*|pharmac\\w*|\\d+\\s?(?:mg|mcg|ml)|blood (?:test|pressure|sugar)|cholesterol|diabet\\w*|asthma\\w*|migraine\\w*|" +
    "depress\\w*|anxiety|anxious|panic attack\\w*|therap\\w*|counsell\\w*|psychiatr\\w*|surgery|operation|hospital\\w*|clinic\\w*|" +
    "doctor\\w*|dr\\.?|gp|nurse\\w*|dentist\\w*|physio\\w*|neurolog\\w*|consultant|scan|x-ray|mri|biopsy|cancer\\w*|tumou?r\\w*|" +
    "pregnan\\w*|miscarr\\w*|infection\\w*|antibiotic\\w*|vaccin\\w*|injur\\w*|fractur\\w*|pain\\w*|ill|illness\\w*|sick|fever|" +
    "weight|calorie\\w*|kcal|bmi)\\b", "i");

  // Words that start with a capital but name no one.
  var NOT_NAMES = new Set(("i i'm i'd i'll i've mum mum's dad dad's mom mom's monday tuesday wednesday thursday friday saturday sunday " +
    "january february march april may june july august september october november december today tomorrow yesterday " +
    "ok okay tv uk us eu am pm the a an and but so my our your his her their it this that we he she they you yes no").split(" "));
  // Parts of a name too common to hide on their own ("Hotel" of "Hotel Avenida").
  var GENERIC = new Set("hotel aunt uncle street road lane clinic studio cafe café bank house the of and mr mrs ms dr st".split(" "));

  var PRESETS = {
    anna: "My sister Anna lives in Lisbon and recommended the Hotel Avenida.",
    leeds: "Decided: I'm turning down the Leeds relocation.\nTom wanted an answer by Friday.\nReasons: the trip back to see Mum would be four hours, all my friends are here, and I'd have to find a new neurologist.\nFelt relieved the moment I sent the email.",
    priya: "Priya bought tickets for the two of us for the concert in August, £40 each.\nShe paid for both on her card, so I owe her £40.",
    phone: "Text Priya on 07700 900461 about Mum's 60th in Hove.",
    health: "Lunch with Priya at Bond Street café.\nBlood test at Fernhill Neurology Clinic on Thursday at 9:15."
  };

  var L = "\\p{L}\\p{N}";
  function esc(s) { return s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"); }
  function supportsUnicode() {
    try { new RegExp("(?<![\\p{L}])\\p{Lu}", "u"); return true; } catch (e) { return false; }
  }
  var UNI = supportsUnicode();
  function bounded(body, flags) {
    return UNI ? new RegExp("(?<![" + L + "])(?:" + body + ")(?![" + L + "])", flags + "u")
               : new RegExp("\\b(?:" + body + ")\\b", flags);
  }
  // Single spaces only, so the words joined back with " " line up with the text.
  var CAPS = UNI ? new RegExp("\\p{Lu}[\\p{L}'’-]*(?: \\p{Lu}[\\p{L}'’-]*)*", "gu") : /[A-Z][A-Za-z'’-]*(?: [A-Z][A-Za-z'’-]*)*/g;
  var EMAIL = /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g;
  var PHONE = /\+?\d[\d ()-]{8,}\d/g;

  function stripPossessive(s) { return s.replace(/['’]s$/, ""); }

  function findMatches(line, names) {
    var spans = [];
    function add(start, end, key, kind, label) {
      for (var i = 0; i < spans.length; i++) {
        if (start < spans[i].end && end > spans[i].start) return;  // first match wins
      }
      spans.push({ start: start, end: end, key: key, kind: kind, label: label });
    }
    function scan(re, cb) {
      re.lastIndex = 0;
      var m;
      while ((m = re.exec(line)) !== null) {
        if (m[0].length === 0) { re.lastIndex++; continue; }
        cb(m);
      }
    }
    scan(EMAIL, function (m) { add(m.index, m.index + m[0].length, "e:" + m[0].toLowerCase(), "email", m[0]); });
    scan(PHONE, function (m) {
      if (m[0].replace(/\D/g, "").length >= 10) add(m.index, m.index + m[0].length, "p:" + m[0].replace(/\D/g, ""), "phone", m[0]);
    });
    // Whole names, longest first, ignoring case.
    var byLength = names.slice().sort(function (a, b) { return b[0].length - a[0].length; });
    byLength.forEach(function (k) {
      scan(bounded(esc(k[0]), "gi"), function (m) { add(m.index, m.index + m[0].length, "k:" + k[0].toLowerCase(), k[1], k[0]); });
    });
    // Distinctive parts of known names, only where written with a capital.
    byLength.forEach(function (k) {
      var parts = k[0].split(/\s+/);
      if (parts.length < 2) return;
      parts.forEach(function (p) {
        if (p.length < 2 || GENERIC.has(p.toLowerCase())) return;
        var cap = p.charAt(0).toUpperCase() + p.slice(1);
        scan(bounded(esc(cap), "g"), function (m) { add(m.index, m.index + m[0].length, "k:" + k[0].toLowerCase(), k[1], k[0]); });
      });
    });
    // Other capitalised words, unless they start a sentence: the browser's stand-in for Gemini Nano's name spotting.
    scan(CAPS, function (m) {
      var words = m[0].split(" ");
      var start = m.index;
      var before = line.slice(0, start).replace(/\s+$/, "");
      var atSentenceStart = before === "" || /[.!?:;—–"“(]$/.test(before);
      // Drop leading words that aren't names (a sentence start, "I", "Mum", a weekday).
      while (words.length && (atSentenceStart || NOT_NAMES.has(stripPossessive(words[0]).toLowerCase()))) {
        start += words[0].length;
        if (line.charAt(start) === " ") start++;
        words.shift();
        atSentenceStart = false;
      }
      // Drop trailing words that aren't names, too.
      while (words.length && NOT_NAMES.has(stripPossessive(words[words.length - 1]).toLowerCase())) words.pop();
      if (!words.length) return;
      var text = words.join(" ");
      var bare = stripPossessive(text);
      if (bare.length < 2) return;
      if (words.length === 1 && GENERIC.has(bare.toLowerCase())) return;
      add(start, start + bare.length, "n:" + bare.toLowerCase(), "name", bare);
    });
    spans.sort(function (a, b) { return a.start - b.start; });
    return spans;
  }

  function seal(text) {
    var tokens = {};        // key -> token
    var counters = {};      // prefix -> n
    var map = [];           // [token, kind, label]
    var lines = text.split("\n");
    var out = [];           // per line: {held: true} or {parts: [string | {token, kind}]}
    var heldCount = 0;

    // First pass: names spotted anywhere in the text are hidden everywhere in it, parts too ("Sofia" of
    // "Sofia Marsh"), as the app hides every name found in the note.
    var names = known.slice();
    lines.forEach(function (line) {
      if (HEALTH.test(line)) return;
      findMatches(line, known).forEach(function (s) {
        if (s.kind !== "name") return;
        var seen = names.some(function (k) { return k[0].toLowerCase() === s.label.toLowerCase(); });
        if (!seen) names.push([s.label, "name"]);
      });
    });

    lines.forEach(function (line) {
      if (HEALTH.test(line)) { out.push({ held: true }); heldCount++; return; }
      var parts = [];
      var pos = 0;
      findMatches(line, names).forEach(function (s) {
        if (s.start > pos) parts.push(line.slice(pos, s.start));
        var token = tokens[s.key];
        if (!token) {
          var prefix = KIND_PREFIX[s.kind] || "THING";
          counters[prefix] = (counters[prefix] || 0) + 1;
          token = "[" + prefix + "_" + counters[prefix] + "]";
          tokens[s.key] = token;
          map.push([token, s.kind, s.label]);
        }
        parts.push({ token: token, kind: s.kind });
        pos = s.end;
      });
      if (pos < line.length) parts.push(line.slice(pos));
      out.push({ parts: parts });
    });
    return { lines: out, map: map, held: heldCount };
  }

  // Recount what would leak, as the ledger does: every known name and part, against the sealed text.
  function plainNameChars(sealedText) {
    var count = 0;
    known.forEach(function (k) {
      var re = bounded(esc(k[0]), "gi");
      var m;
      while ((m = re.exec(sealedText)) !== null) count += m[0].length;
    });
    return count;
  }

  var input = doc.getElementById("seal-text");
  var output = doc.getElementById("seal-out");
  var mapEl = doc.getElementById("seal-map");
  var sumEl = doc.getElementById("seal-sum");
  var knownEl = doc.getElementById("known-list");
  var addForm = doc.getElementById("add-name");
  var presetBtns = Array.prototype.slice.call(doc.querySelectorAll("[data-preset]"));

  function tokSpan(token, kind) {
    var s = doc.createElement("span");
    s.className = "tok tok-" + kind;
    s.textContent = token;
    return s;
  }

  function render() {
    if (!input || !output) return;
    var text = input.value;
    var result = seal(text);
    output.textContent = "";
    var sealedPlain = "";

    if (!text.trim()) {
      var empty = doc.createElement("span");
      empty.className = "empty";
      empty.textContent = "Type something to see it sealed.";
      output.appendChild(empty);
    } else {
      result.lines.forEach(function (line, i) {
        if (i > 0) { output.appendChild(doc.createTextNode("\n")); sealedPlain += "\n"; }
        if (line.held) {
          var h = doc.createElement("span");
          h.className = "held";
          h.innerHTML = '<svg class="ic" aria-hidden="true"><use href="#i-lock"/></svg>';
          h.appendChild(doc.createTextNode("Line left out: it mentions health"));
          output.appendChild(h);
          return;
        }
        line.parts.forEach(function (p) {
          if (typeof p === "string") { output.appendChild(doc.createTextNode(p)); sealedPlain += p; }
          else { output.appendChild(tokSpan(p.token, p.kind)); sealedPlain += p.token; }
        });
      });
    }

    mapEl.textContent = "";
    if (!result.map.length) {
      var none = doc.createElement("p");
      none.className = "none";
      none.textContent = "No names to hide in this text.";
      mapEl.appendChild(none);
    }
    result.map.forEach(function (row) {
      var div = doc.createElement("div");
      var dt = doc.createElement("dt");
      dt.appendChild(tokSpan(row[0], row[1]));
      var dd = doc.createElement("dd");
      dd.textContent = row[2] + (row[1] === "name" ? " (spotted on the phone)" : "");
      div.appendChild(dt);
      div.appendChild(dd);
      mapEl.appendChild(div);
    });

    var n = result.map.length;
    var leaked = plainNameChars(sealedPlain);
    var parts = [];
    parts.push(n === 1 ? "1 name hidden." : n + " names hidden.");
    if (result.held) parts.push(result.held === 1 ? "1 line kept on the phone." : result.held + " lines kept on the phone.");
    parts.push(leaked + " characters of names sent without hiding.");
    sumEl.textContent = parts.join(" ");
  }

  function renderKnown() {
    if (!knownEl) return;
    knownEl.textContent = "";
    known.forEach(function (k, i) {
      var li = doc.createElement("li");
      var name = doc.createElement("span");
      name.textContent = k[0];
      var kind = doc.createElement("span");
      kind.className = "k-kind";
      kind.textContent = KIND_LABEL[k[1]] || k[1];
      var rm = doc.createElement("button");
      rm.type = "button";
      rm.setAttribute("aria-label", "Forget " + k[0]);
      rm.innerHTML = '<svg class="ic" aria-hidden="true"><use href="#i-x"/></svg>';
      rm.addEventListener("click", function () {
        known.splice(i, 1);
        renderKnown();
        render();
        var next = knownEl.querySelectorAll("button")[Math.min(i, known.length - 1)];
        if (next) next.focus(); else if (input) input.focus();
      });
      li.appendChild(name);
      li.appendChild(kind);
      li.appendChild(rm);
      knownEl.appendChild(li);
    });
  }

  function setPreset(key) {
    presetBtns.forEach(function (b) { b.setAttribute("aria-pressed", b.getAttribute("data-preset") === key ? "true" : "false"); });
  }

  if (input) {
    input.addEventListener("input", function () { setPreset(null); render(); });
    presetBtns.forEach(function (b) {
      b.addEventListener("click", function () {
        var key = b.getAttribute("data-preset");
        input.value = PRESETS[key] || "";
        setPreset(key);
        render();
      });
    });
    if (addForm) {
      addForm.addEventListener("submit", function (e) {
        e.preventDefault();
        var field = doc.getElementById("add-name-text");
        var kind = doc.getElementById("add-name-kind").value;
        var name = field.value.trim().replace(/\s+/g, " ");
        if (name.length < 2) { field.focus(); return; }
        var exists = known.some(function (k) { return k[0].toLowerCase() === name.toLowerCase(); });
        if (!exists) known.push([name, kind]);
        field.value = "";
        renderKnown();
        render();
        field.focus();
      });
    }
    setPreset("anna");
    renderKnown();
    render();
  }
})();
