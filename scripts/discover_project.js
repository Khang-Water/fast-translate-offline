#!/usr/bin/env node
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

// Load @understand-anything/core for createIgnoreFilter
let createIgnoreFilter = null;
try {
  const core = require('/home/minhk/.understand-anything/repo/understand-anything-plugin/packages/core');
  createIgnoreFilter = core.createIgnoreFilter;
} catch (e) {
  try {
    const core = require('@understand-anything/core');
    createIgnoreFilter = core.createIgnoreFilter;
  } catch (e2) {
    process.stderr.write('Warning: Could not load @understand-anything/core. Using fallback mock ignore filter.\n');
  }
}

// Step 3 Language Mappings
const LANGUAGE_BY_EXT = {
  '.ts': 'typescript', '.tsx': 'typescript',
  '.js': 'javascript', '.jsx': 'javascript',
  '.py': 'python',
  '.go': 'go',
  '.rs': 'rust',
  '.java': 'java',
  '.rb': 'ruby',
  '.cpp': 'cpp', '.cc': 'cpp', '.cxx': 'cpp', '.h': 'cpp', '.hpp': 'cpp',
  '.c': 'c',
  '.cs': 'csharp',
  '.swift': 'swift',
  '.kt': 'kotlin',
  '.php': 'php',
  '.vue': 'vue',
  '.svelte': 'svelte',
  '.sh': 'shell', '.bash': 'shell',
  '.ps1': 'powershell',
  '.bat': 'batch', '.cmd': 'batch',
  '.md': 'markdown', '.rst': 'markdown',
  '.yaml': 'yaml', '.yml': 'yaml',
  '.json': 'json',
  '.jsonc': 'jsonc',
  '.toml': 'toml',
  '.sql': 'sql',
  '.graphql': 'graphql', '.gql': 'graphql',
  '.proto': 'protobuf',
  '.tf': 'terraform', '.tfvars': 'terraform',
  '.html': 'html', '.htm': 'html',
  '.css': 'css', '.scss': 'css', '.sass': 'css', '.less': 'css',
  '.xml': 'xml',
  '.cfg': 'config', '.ini': 'config', '.env': 'config'
};

const LANGUAGE_BY_FILENAME = {
  'Dockerfile': 'dockerfile',
  'Makefile': 'makefile',
  'Jenkinsfile': 'jenkinsfile'
};

function getExtension(filename) {
  const ext = path.extname(filename);
  return ext ? ext.toLowerCase() : '';
}

function detectLanguage(filePath) {
  const base = path.basename(filePath);
  const ext = getExtension(base);

  if (base === 'Dockerfile' || base.startsWith('Dockerfile.')) return 'dockerfile';
  if (base === 'Makefile' || base.startsWith('Makefile.')) return 'makefile';
  if (base === 'Jenkinsfile') return 'jenkinsfile';

  if (ext && LANGUAGE_BY_EXT[ext]) {
    return LANGUAGE_BY_EXT[ext];
  }
  
  if (ext) {
    return ext.slice(1);
  }

  const byFilename = LANGUAGE_BY_FILENAME[base];
  if (byFilename) return byFilename;

  return 'unknown';
}

// Step 4 File Category Mappings
function detectCategory(filePath) {
  const base = path.basename(filePath);
  const ext = getExtension(base);
  const posix = filePath.split(path.sep).join('/');

  // Docs
  if (['.md', '.rst', '.txt'].includes(ext) && base !== 'LICENSE') {
    return 'docs';
  }

  // Config
  const configExtensions = ['.yaml', '.yml', '.json', '.jsonc', '.toml', '.xml', '.cfg', '.ini', '.env'];
  const configNames = ['tsconfig.json', 'package.json', 'pyproject.toml', 'Cargo.toml', 'go.mod'];
  if (configExtensions.includes(ext) || configNames.includes(base)) {
    // Check if it's infra first (like docker-compose.yml)
    if (base.startsWith('docker-compose.') || base === 'compose.yml' || base === 'compose.yaml' || posix.startsWith('.github/workflows/')) {
      return 'infra';
    }
    return 'config';
  }

  // Infra
  if (base === 'Dockerfile' || base.startsWith('Dockerfile.') || base.startsWith('docker-compose.') || base === 'compose.yml' || base === 'compose.yaml' ||
      ['.tf', '.tfvars'].includes(ext) ||
      ['Makefile', 'Jenkinsfile', 'Procfile', 'Vagrantfile', '.gitlab-ci.yml'].includes(base) ||
      posix.startsWith('.github/workflows/') || posix.startsWith('.circleci/') ||
      posix.includes('k8s/') || posix.includes('kubernetes/') ||
      base.endsWith('.k8s.yaml') || base.endsWith('.k8s.yml')) {
    return 'infra';
  }

  // Data
  const dataExtensions = ['.sql', '.graphql', '.gql', '.proto', '.prisma', '.csv'];
  if (dataExtensions.includes(ext) || base.endsWith('.schema.json')) {
    return 'data';
  }

  // Script
  const scriptExtensions = ['.sh', '.bash', '.ps1', '.bat'];
  if (scriptExtensions.includes(ext)) {
    return 'script';
  }

  // Markup
  const markupExtensions = ['.html', '.htm', '.css', '.scss', '.sass', '.less'];
  if (markupExtensions.includes(ext)) {
    return 'markup';
  }

  // All other extensions -> code
  return 'code';
}

// Step 2 Exclusion Filtering (Hardcoded Defaults)
function isDefaultExcluded(rel) {
  const parts = rel.split('/');
  const base = parts[parts.length - 1];
  const ext = getExtension(base);

  // Dependency directories
  const depDirs = ['node_modules', '.git', 'vendor', 'venv', '.venv', '__pycache__'];
  if (parts.some(p => depDirs.includes(p))) return true;

  // Build output (directory segment matching dist/, build/, etc.)
  const buildDirs = ['dist', 'build', 'out', 'coverage', '.next', '.cache', '.turbo', 'target', 'obj'];
  const dirSegments = parts.slice(0, -1);
  if (dirSegments.some(p => buildDirs.includes(p))) return true;

  // Lock files
  if (base.endsWith('.lock')) return true;
  if (['package-lock.json', 'yarn.lock', 'pnpm-lock.yaml'].includes(base)) return true;

  // Binary/asset files
  const binaryExtensions = ['.png', '.jpg', '.jpeg', '.gif', '.svg', '.ico', '.woff', '.woff2', '.ttf', '.eot', '.mp3', '.mp4', '.pdf', '.zip', '.tar', '.gz'];
  if (binaryExtensions.includes(ext)) return true;

  // Generated files
  if (base.endsWith('.min.js') || base.endsWith('.min.css') || base.endsWith('.map')) return true;
  if (/\.generated\.[^/]+$/i.test(base)) return true;

  // IDE/editor config
  const ideDirs = ['.idea', '.vscode'];
  if (parts.some(p => ideDirs.includes(p))) return true;

  // Misc non-source
  if (['LICENSE', '.gitignore', '.editorconfig', '.prettierrc'].includes(base)) return true;
  if (base.startsWith('.eslintrc')) return true;
  if (base.endsWith('.log')) return true;

  return false;
}

// File discovery
function enumerateViaGit(projectRoot) {
  const result = spawnSync('git', ['ls-files', '-z', '-co', '--exclude-standard'], {
    cwd: projectRoot,
    encoding: 'utf-8',
    maxBuffer: 64 * 1024 * 1024
  });
  if (result.status !== 0 || !result.stdout) return null;
  return result.stdout.split('\0').filter(Boolean).map(p => p.split(path.sep).join('/'));
}

function enumerateViaWalk(projectRoot) {
  const out = [];
  const HARD_SKIP_DIRS = new Set(['node_modules', '.git', 'vendor', 'venv', '.venv', '__pycache__']);

  function walk(absDir) {
    let entries;
    try {
      entries = fs.readdirSync(absDir, { withFileTypes: true });
    } catch (err) {
      return;
    }
    entries.sort((a, b) => a.name.localeCompare(b.name));
    for (const ent of entries) {
      if (ent.isDirectory()) {
        if (HARD_SKIP_DIRS.has(ent.name)) continue;
        walk(path.join(absDir, ent.name));
      } else if (ent.isFile()) {
        const rel = path.relative(projectRoot, path.join(absDir, ent.name)).split(path.sep).join('/');
        if (rel) out.push(rel);
      }
    }
  }

  walk(projectRoot);
  return out;
}

// Line counting
function countLinesJS(absPath) {
  try {
    const buf = fs.readFileSync(absPath);
    let count = 0;
    for (let i = 0; i < buf.length; i++) {
      if (buf[i] === 10) count++;
    }
    return count;
  } catch (e) {
    return 0;
  }
}

function countLinesBatched(projectRoot, relPaths) {
  const counts = {};
  const absPaths = relPaths.map(p => path.join(projectRoot, p));
  
  if (relPaths.length < 500) {
    for (let i = 0; i < relPaths.length; i++) {
      counts[relPaths[i]] = countLinesJS(absPaths[i]);
    }
    return counts;
  }

  const batchSize = 100;
  for (let i = 0; i < absPaths.length; i += batchSize) {
    const batchAbs = absPaths.slice(i, i + batchSize);
    const batchRel = relPaths.slice(i, i + batchSize);
    const result = spawnSync('wc', ['-l', ...batchAbs], { encoding: 'utf-8' });
    if (result.status === 0 && result.stdout) {
      const lines = result.stdout.split('\n');
      for (const line of lines) {
        const trimmed = line.trim();
        if (!trimmed || trimmed.endsWith(' total')) continue;
        const match = trimmed.match(/^(\d+)\s+(.+)$/);
        if (match) {
          const count = parseInt(match[1], 10);
          const absP = match[2];
          const index = batchAbs.indexOf(absP);
          if (index !== -1) {
            counts[batchRel[index]] = count;
          }
        }
      }
    }
    // Fallback for any missing in counts
    for (const rel of batchRel) {
      if (counts[rel] === undefined) {
        counts[rel] = countLinesJS(path.join(projectRoot, rel));
      }
    }
  }
  return counts;
}

// Import resolution helpers
function resolveJavaKotlinImport(importName, isKotlin, discoveredPaths) {
  const suffixKt = importName.replace(/\./g, '/') + '.kt';
  const suffixJava = importName.replace(/\./g, '/') + '.java';
  return discoveredPaths.find(p => p.endsWith(suffixKt) || p.endsWith(suffixJava));
}

function resolvePythonModule(baseMod, importedNames, discoveredPaths, imports) {
  const fileProbe = baseMod + '.py';
  const initProbe = baseMod + '/__init__.py';

  let matchedPackage = false;
  if (discoveredPaths.includes(fileProbe)) {
    imports.add(fileProbe);
  } else if (discoveredPaths.includes(initProbe)) {
    imports.add(initProbe);
    matchedPackage = true;
  }

  if (matchedPackage && importedNames.length > 0) {
    for (const name of importedNames) {
      const subFileProbe = baseMod + '/' + name + '.py';
      const subInitProbe = baseMod + '/' + name + '/__init__.py';
      if (discoveredPaths.includes(subFileProbe)) {
        imports.add(subFileProbe);
      } else if (discoveredPaths.includes(subInitProbe)) {
        imports.add(subInitProbe);
      }
    }
  }
}

function extractPythonImports(content, filePath, discoveredPaths) {
  const imports = new Set();
  const lines = content.split('\n');
  const fileDir = filePath.includes('/') ? filePath.substring(0, filePath.lastIndexOf('/')) : '';

  for (const line of lines) {
    const clean = line.trim();
    if (clean.startsWith('#')) continue;

    // 1. Relative imports
    let match = clean.match(/^from\s+(\.+)([\w\.]*)\s+import\s+(.+)$/);
    if (match) {
      const dots = match[1];
      const mod = match[2];
      const importedNames = match[3].split(',').map(n => n.trim().split(/\s+as\s+/)[0]).filter(Boolean);

      let targetDir = fileDir;
      for (let i = 1; i < dots.length; i++) {
        const lastSlash = targetDir.lastIndexOf('/');
        if (lastSlash === -1) {
          targetDir = '';
          break;
        }
        targetDir = targetDir.substring(0, lastSlash);
      }

      const modPath = mod ? mod.replace(/\./g, '/') : '';
      const baseMod = targetDir ? (modPath ? targetDir + '/' + modPath : targetDir) : modPath;

      resolvePythonModule(baseMod, importedNames, discoveredPaths, imports);
      continue;
    }

    // 2. Absolute from imports
    match = clean.match(/^from\s+([\w\.]+)\s+import\s+(.+)$/);
    if (match) {
      const mod = match[1];
      const importedNames = match[2].split(',').map(n => n.trim().split(/\s+as\s+/)[0]).filter(Boolean);
      const baseMod = mod.replace(/\./g, '/');
      resolvePythonModule(baseMod, importedNames, discoveredPaths, imports);
      continue;
    }

    // 3. Simple absolute imports
    match = clean.match(/^import\s+([\w\.,\s]+)$/);
    if (match) {
      const parts = match[1].split(',').map(p => p.trim().split(/\s+as\s+/)[0]);
      for (const part of parts) {
        const baseMod = part.replace(/\./g, '/');
        resolvePythonModule(baseMod, [], discoveredPaths, imports);
      }
      continue;
    }
  }
  return Array.from(imports);
}

function extractCppImports(content, filePath, discoveredPaths) {
  const imports = new Set();
  const lines = content.split('\n');
  const fileDir = filePath.includes('/') ? filePath.substring(0, filePath.lastIndexOf('/')) : '';

  for (const line of lines) {
    const clean = line.trim();
    const match = clean.match(/^#include\s+["<]([^">]+)[">]/);
    if (match) {
      const includePath = match[1];
      const relProbe = fileDir ? fileDir + '/' + includePath : includePath;
      const includeProbe = 'include/' + includePath;
      const srcProbe = 'src/' + includePath;
      const bareProbe = includePath;

      const probes = [relProbe, includeProbe, srcProbe, bareProbe];
      for (const probe of probes) {
        const normalized = probe.replace(/\/+/g, '/');
        if (discoveredPaths.includes(normalized)) {
          imports.add(normalized);
          break;
        }
      }
    }
  }
  return Array.from(imports);
}

function resolveRelativePath(dir, rel) {
  const parts = dir ? dir.split('/') : [];
  const relParts = rel.split('/');
  for (const part of relParts) {
    if (part === '.') continue;
    if (part === '..') {
      parts.pop();
    } else {
      parts.push(part);
    }
  }
  return parts.join('/');
}

function resolveImports(fileEntry, content, discoveredPaths) {
  const lang = fileEntry.language;
  const filePath = fileEntry.path;

  if (fileEntry.fileCategory !== 'code') {
    return [];
  }

  if (lang === 'kotlin' || lang === 'java') {
    const imports = new Set();
    const lines = content.split('\n');
    for (const line of lines) {
      const clean = line.trim();
      const match = clean.match(/^import\s+([\w\.]+);?/);
      if (match) {
        const importName = match[1];
        const resolved = resolveJavaKotlinImport(importName, lang === 'kotlin', discoveredPaths);
        if (resolved) {
          imports.add(resolved);
        }
      }
    }
    return Array.from(imports);
  }

  if (lang === 'python') {
    return extractPythonImports(content, filePath, discoveredPaths);
  }

  if (lang === 'cpp' || lang === 'c') {
    return extractCppImports(content, filePath, discoveredPaths);
  }

  if (lang === 'typescript' || lang === 'javascript') {
    const imports = new Set();
    const lines = content.split('\n');
    const fileDir = filePath.includes('/') ? filePath.substring(0, filePath.lastIndexOf('/')) : '';
    for (const line of lines) {
      const clean = line.trim();
      let match = clean.match(/(?:import|from|require)\s*\(?\s*['"](\.\.?\/[^'"]+)['"]\)?/);
      if (match) {
        const relImport = match[1];
        const resolvedBase = resolveRelativePath(fileDir, relImport);
        const extensions = ['.ts', '.tsx', '.js', '.jsx', '/index.ts', '/index.js', '/index.tsx', '/index.jsx'];
        for (const ext of extensions) {
          const probe = resolvedBase + ext;
          if (discoveredPaths.includes(probe)) {
            imports.add(probe);
            break;
          }
        }
      }
    }
    return Array.from(imports);
  }

  return [];
}

async function main() {
  const projectRoot = process.argv[2];
  const outputPath = process.argv[3];

  if (!projectRoot || !outputPath) {
    process.stderr.write('Error: projectRoot and outputPath are required.\n');
    process.exit(1);
  }

  if (!fs.existsSync(projectRoot) || !fs.statSync(projectRoot).isDirectory()) {
    process.stderr.write('Error: projectRoot is not a directory.\n');
    process.exit(1);
  }

  // 1. File Discovery
  let candidates = enumerateViaGit(projectRoot);
  if (candidates === null) {
    candidates = enumerateViaWalk(projectRoot);
  }

  // 2. Ignore Filter (Defaults + User-configured)
  let combined = null;
  const ignoreFileExists = fs.existsSync(path.join(projectRoot, '.understandignore')) ||
                           fs.existsSync(path.join(projectRoot, '.understand-anything', '.understandignore'));

  if (ignoreFileExists && createIgnoreFilter) {
    combined = createIgnoreFilter(projectRoot);
  }

  let filteredByIgnore = 0;
  const kept = [];

  for (const rel of candidates) {
    const isDefault = isDefaultExcluded(rel);
    let isIgnored = isDefault;

    if (combined) {
      isIgnored = combined.isIgnored(rel);
      // Track counts of additional files removed beyond Step 2's baseline
      if (isIgnored && !isDefault) {
        filteredByIgnore++;
      }
    }

    if (!isIgnored) {
      kept.push(rel);
    }
  }

  // 3. Line Counting and Categories
  const lineCounts = countLinesBatched(projectRoot, kept);
  const files = [];

  for (const rel of kept) {
    files.push({
      path: rel,
      language: detectLanguage(rel),
      sizeLines: lineCounts[rel] || 0,
      fileCategory: detectCategory(rel)
    });
  }

  // Sort files by path deterministically
  files.sort((a, b) => a.path.localeCompare(b.path));

  // 4. Framework Detection & README head extraction
  const frameworks = new Set();
  let readmeHead = '';
  let rawDescription = '';
  let readmeTitle = '';

  const readmePath = [
    path.join(projectRoot, 'README.md'),
    path.join(projectRoot, 'readme.md'),
    path.join(projectRoot, 'README.markdown')
  ].find(p => fs.existsSync(p));

  if (readmePath) {
    try {
      const readmeContent = fs.readFileSync(readmePath, 'utf-8');
      const lines = readmeContent.split('\n');
      readmeHead = lines.slice(0, 10).join('\n');

      // Extract title from README (e.g. # TranslationApp)
      for (const line of lines) {
        const match = line.trim().match(/^#\s+(.+)$/);
        if (match) {
          readmeTitle = match[1].trim();
          break;
        }
      }

      // Framework keywords from README
      if (/sherpa-onnx/i.test(readmeContent)) frameworks.add('sherpa-onnx');
      if (/piper/i.test(readmeContent)) frameworks.add('Piper');
      if (/onnx/i.test(readmeContent)) frameworks.add('ONNX');
      if (/opus-mt/i.test(readmeContent)) frameworks.add('OPUS-MT');
      if (/android/i.test(readmeContent)) frameworks.add('Android');
      if (/kotlin/i.test(readmeContent)) frameworks.add('Kotlin');
    } catch (e) {
      // ignore
    }
  }

  // Parse package manifests
  const packageJsonPath = path.join(projectRoot, 'package.json');
  if (fs.existsSync(packageJsonPath)) {
    try {
      const pkg = JSON.parse(fs.readFileSync(packageJsonPath, 'utf-8'));
      if (pkg.name) {
        frameworks.add(pkg.name);
      }
      if (pkg.description) {
        rawDescription = pkg.description;
      }
      const deps = Object.keys(pkg.dependencies || {}).concat(Object.keys(pkg.devDependencies || {}));
      const knownDeps = ['react', 'vue', 'svelte', '@angular/core', 'express', 'fastify', 'koa', 'next', 'nuxt', 'vite', 'vitest', 'jest', 'mocha', 'tailwindcss', 'prisma', 'typeorm', 'sequelize', 'mongoose', 'redux', 'zustand', 'mobx'];
      for (const d of deps) {
        if (knownDeps.includes(d)) frameworks.add(d);
      }
    } catch (e) {}
  }

  // Parse Cargo.toml
  const cargoTomlPath = path.join(projectRoot, 'Cargo.toml');
  if (fs.existsSync(cargoTomlPath)) {
    frameworks.add('Rust');
    try {
      const cargoContent = fs.readFileSync(cargoTomlPath, 'utf-8');
      if (/actix-web/i.test(cargoContent)) frameworks.add('actix-web');
      if (/axum/i.test(cargoContent)) frameworks.add('axum');
      if (/rocket/i.test(cargoContent)) frameworks.add('rocket');
      if (/tokio/i.test(cargoContent)) frameworks.add('tokio');
    } catch (e) {}
  }

  // Parse build.gradle.kts / build.gradle / settings.gradle.kts / gradle.properties
  const buildGradlePath = path.join(projectRoot, 'build.gradle');
  const buildGradleKtsPath = path.join(projectRoot, 'build.gradle.kts');
  const appBuildGradleKtsPath = path.join(projectRoot, 'app/build.gradle.kts');

  if (fs.existsSync(buildGradlePath) || fs.existsSync(buildGradleKtsPath) || fs.existsSync(appBuildGradleKtsPath)) {
    frameworks.add('Android');
    frameworks.add('Kotlin');
    frameworks.add('Gradle');
  }

  // Infrastructure tooling presence checks
  const keptPaths = files.map(f => f.path);
  if (keptPaths.some(p => p.startsWith('.github/workflows/'))) frameworks.add('GitHub Actions');
  if (keptPaths.some(p => p.includes('Dockerfile'))) frameworks.add('Docker');
  if (keptPaths.some(p => p.includes('docker-compose.'))) frameworks.add('Docker Compose');
  if (keptPaths.some(p => p.endsWith('.tf'))) frameworks.add('Terraform');

  // 5. Complexity estimation
  const totalFiles = files.length;
  let estimatedComplexity = 'small';
  if (totalFiles > 500) estimatedComplexity = 'very-large';
  else if (totalFiles > 150) estimatedComplexity = 'large';
  else if (totalFiles > 30) estimatedComplexity = 'moderate';

  // 6. Project Name
  let name = readmeTitle || path.basename(projectRoot);

  // 7. Import Resolution
  const importMap = {};
  for (const file of files) {
    if (file.fileCategory === 'code') {
      try {
        const content = fs.readFileSync(path.join(projectRoot, file.path), 'utf-8');
        importMap[file.path] = resolveImports(file, content, keptPaths);
      } catch (e) {
        importMap[file.path] = [];
      }
    } else {
      importMap[file.path] = [];
    }
  }

  // Languages extraction
  const languagesSet = new Set(files.map(f => f.language));
  const languages = Array.from(languagesSet).sort();

  const result = {
    scriptCompleted: true,
    name,
    rawDescription,
    readmeHead,
    languages,
    frameworks: Array.from(frameworks).sort(),
    files,
    totalFiles,
    filteredByIgnore,
    estimatedComplexity,
    importMap
  };

  fs.mkdirSync(path.dirname(outputPath), { recursive: true });
  fs.writeFileSync(outputPath, JSON.stringify(result, null, 2), 'utf-8');
  process.stderr.write(`Scan complete: ${totalFiles} files, complexity: ${estimatedComplexity}\n`);
}

main().catch(err => {
  process.stderr.write(`Fatal script error: ${err.message}\n${err.stack}\n`);
  process.exit(1);
});
