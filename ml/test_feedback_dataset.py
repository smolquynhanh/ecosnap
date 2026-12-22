import io
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import MagicMock

from auto_retrain import Api, feedback_ids_from_zip
from feedback_dataset import CANONICAL_CLASSES, merge_training_workspace


def batch(ids, cursor):
    raw = io.BytesIO()
    with zipfile.ZipFile(raw, "w") as page:
        lines = ["feedback_id,scan_id,zip_entry_path"]
        for i in ids:
            path = f"paper/{i}_sample.jpg"
            page.writestr(path, str(i))
            lines.append(f"{i},{i},{path}")
        page.writestr("manifest.csv", "\n".join(lines))
        page.writestr("next_cursor.txt", str(cursor))
    response = MagicMock()
    response.__enter__.return_value.iter_content.return_value = [raw.getvalue()]
    return response


class FeedbackTest(unittest.TestCase):
    def test_after_two_thousand_and_missing_images(self):
        api = Api.__new__(Api)
        api.base, api.timeout, api.s = "mock", 10, MagicMock()
        api.s.get.side_effect = [batch(range(1, 2001), 2000), batch([], 4000), batch([4001], 0)]
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "data.zip"
            api.download_zip(archive, 2000)
            self.assertEqual(feedback_ids_from_zip(archive), [*range(1, 2001), 4001])
            self.assertEqual([call.kwargs["params"]["after_id"] for call in api.s.get.call_args_list], [0, 2000, 4000])

    def test_old_images_cannot_replace_missing_new_samples(self):
        api = Api.__new__(Api)
        api.get = MagicMock()
        first = {"data": [{"id": 7}, {"id": 9}], "limit": 2, "total": 3}
        second = {"data": [{"id": 11}], "limit": 2, "total": 3}
        api.get.return_value.json.side_effect = [first, second, first, second]
        self.assertFalse(api.enough_new_images({1, 2, 3, 7}, 2))
        self.assertTrue(api.enough_new_images({1, 7, 11}, 2))
        self.assertEqual([call.kwargs["page"] for call in api.get.call_args_list], [1, 2, 1, 2])

    def test_oversampling_does_not_mark_validation_as_training(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for label in CANONICAL_CLASSES:
                folder = root / "base" / label
                folder.mkdir(parents=True)
                (folder / "sample.jpg").write_bytes(b"sample")
            archive = root / "data.zip"
            archive.write_bytes(batch(range(1, 41), 0).__enter__.return_value.iter_content.return_value[0])
            usage = {"feedback_ids": [], "holdout_ids": []}
            counts = merge_training_workspace(root / "base", archive, 3, root / "train", root / "val", usage=usage)
            train, val = set(usage["feedback_ids"]), set(usage["holdout_ids"])
            self.assertTrue(train and val)
            self.assertFalse(train & val)
            self.assertEqual(train | val, set(range(1, 41)))
            self.assertEqual(counts["paper"], 1 + 3 * len(train))
            for i in val:
                self.assertTrue((root / "val" / "paper" / f"rw_{i}_sample.jpg").is_file())
                self.assertFalse((root / "train" / "paper" / f"fb_r0_{i}_sample.jpg").exists())
