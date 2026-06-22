import csv
import importlib.util
import struct
import tempfile
import unittest
import wave
from pathlib import Path


SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "prepare_sample_audio_bundle.py"


def load_module():
    spec = importlib.util.spec_from_file_location("prepare_sample_audio_bundle", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class PrepareSampleAudioBundleTests(unittest.TestCase):
    def test_rows_url_uses_huggingface_dataset_server(self):
        module = load_module()

        url = module.rows_url("google/fleurs", "vi_vn", "validation", 3, 2)

        self.assertTrue(url.startswith("https://datasets-server.huggingface.co/rows?"))
        self.assertIn("dataset=google%2Ffleurs", url)
        self.assertIn("config=vi_vn", url)
        self.assertIn("split=validation", url)
        self.assertIn("offset=3", url)
        self.assertIn("length=2", url)

    def test_write_manifest_includes_clean_and_noisy_for_en_and_vi(self):
        module = load_module()
        rows = [
            module.ManifestRow("EN", "clean", Path("en.wav"), "hello", "google/fleurs", "en_us/validation", "clean"),
            module.ManifestRow("EN", "noisy_snr10", Path("en_snr10.wav"), "hello", "google/fleurs", "en_us/validation", "noisy"),
            module.ManifestRow("VI", "clean", Path("vi.wav"), "xin chao", "google/fleurs", "vi_vn/validation", "clean"),
            module.ManifestRow("VI", "noisy_snr10", Path("vi_snr10.wav"), "xin chao", "google/fleurs", "vi_vn/validation", "noisy"),
        ]

        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp) / "manifest.csv"
            module.write_manifest(manifest, rows)

            with manifest.open("r", encoding="utf-8-sig") as f:
                loaded = list(csv.DictReader(f))
        self.assertEqual(
            {(row["language"], row["condition"]) for row in loaded},
            {
                ("EN", "clean"),
                ("EN", "noisy_snr10"),
                ("VI", "clean"),
                ("VI", "noisy_snr10"),
            },
        )
        self.assertEqual(loaded[0]["audio_path"], "en.wav")

    def test_read_wav_samples_accepts_float32_wav(self):
        module = load_module()

        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "float.wav"
            data = struct.pack("<ff", -0.5, 0.5)
            fmt = struct.pack("<HHIIHH", 3, 1, 16000, 16000 * 4, 4, 32)
            payload = (
                b"RIFF"
                + struct.pack("<I", 4 + (8 + len(fmt)) + (8 + len(data)))
                + b"WAVE"
                + b"fmt "
                + struct.pack("<I", len(fmt))
                + fmt
                + b"data"
                + struct.pack("<I", len(data))
                + data
            )
            path.write_bytes(payload)

            params, samples = module.read_wav_samples(path)
            out = Path(tmp) / "pcm16.wav"
            module.write_pcm16_wav(out, params, samples)

            self.assertEqual(params.nchannels, 1)
            self.assertEqual(params.framerate, 16000)
            self.assertEqual(samples, [-16384, 16384])
            with wave.open(str(out), "rb") as reader:
                self.assertEqual(reader.getsampwidth(), 2)

    def test_normalize_wav_file_rewrites_float32_as_pcm16(self):
        module = load_module()

        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "clean.wav"
            data = struct.pack("<ff", -0.25, 0.25)
            fmt = struct.pack("<HHIIHH", 3, 1, 16000, 16000 * 4, 4, 32)
            payload = (
                b"RIFF"
                + struct.pack("<I", 4 + (8 + len(fmt)) + (8 + len(data)))
                + b"WAVE"
                + b"fmt "
                + struct.pack("<I", len(fmt))
                + fmt
                + b"data"
                + struct.pack("<I", len(data))
                + data
            )
            path.write_bytes(payload)

            module.normalize_pcm16_wav(path)

            with wave.open(str(path), "rb") as reader:
                self.assertEqual(reader.getnchannels(), 1)
                self.assertEqual(reader.getframerate(), 16000)
                self.assertEqual(reader.getsampwidth(), 2)


if __name__ == "__main__":
    unittest.main()
