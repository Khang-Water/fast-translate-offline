const fs = require('fs');
const path = require('path');

const srcPath = '/home/minhk/fast-translation/.understand-anything/tmp/ua-scan-results.json';
const destPath = '/home/minhk/fast-translation/.understand-anything/intermediate/scan-result.json';

if (!fs.existsSync(srcPath)) {
  process.stderr.write(`Error: source file not found at ${srcPath}\n`);
  process.exit(1);
}

try {
  const rawData = JSON.parse(fs.readFileSync(srcPath, 'utf-8'));

  // Authoritative Description synthesis (based on README context and manifests)
  let description = "On-device English-Vietnamese-Chinese push-to-talk speech-to-speech interpreter for Android, running local ASR, machine translation, and TTS without internet requirements.";

  // Append note if total files > 100
  if (rawData.totalFiles > 100) {
    description += " Note: this project has over 100 source files; consider scoping analysis to a subdirectory for faster results.";
  }

  // Make sure project name is set correctly (authoritative name is TranslationApp)
  const name = (rawData.name && rawData.name !== 'fast-translation') ? rawData.name : 'TranslationApp';

  const finalResult = {
    name: name,
    description: description,
    languages: rawData.languages,
    frameworks: rawData.frameworks,
    files: rawData.files,
    totalFiles: rawData.totalFiles,
    filteredByIgnore: rawData.filteredByIgnore,
    estimatedComplexity: rawData.estimatedComplexity,
    importMap: rawData.importMap
  };

  const destDir = path.dirname(destPath);
  fs.mkdirSync(destDir, { recursive: true });
  fs.writeFileSync(destPath, JSON.stringify(finalResult, null, 2), 'utf-8');

  process.stderr.write(`Assembled final scan results successfully. Output size: ${rawData.totalFiles} files.\n`);
} catch (e) {
  process.stderr.write(`Error during assembly: ${e.message}\n${e.stack}\n`);
  process.exit(1);
}
