"""Research comparator controls; requires the original package versions."""
from pathlib import Path
import tempfile
import unittest

import numpy as np
from compare_recovered import BLOCK, compare, sha


class ComparatorControls(unittest.TestCase):
    def test_hash_shape_and_alignment_guards(self):
        n = BLOCK + 128
        x = np.zeros((n, 2), dtype="<f8")
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "candidate.f64"

            def evaluate(v):
                v.tofile(p)
                return compare(x, p, sha(p), n)

            exact = evaluate(x)
            self.assertTrue(exact["passes"])
            self.assertEqual(exact["maxAbs"], 0.)
            self.assertEqual(exact["nonzero"], 0)
            y = x.copy()
            y[BLOCK, 1] = 1e-9
            changed = evaluate(y)
            self.assertFalse(changed["passes"])
            self.assertEqual(changed["boundaryMax"], 1e-9)
            self.assertEqual(changed["maxFrame"], BLOCK)
            self.assertEqual(changed["maxChannel"], 1)
            with self.assertRaisesRegex(ValueError, "anchor"):
                compare(x, p, "0" * 64, n)
            y[BLOCK, 1] = float("nan")
            y.tofile(p)
            with self.assertRaisesRegex(ValueError, "Nonfinite PCM"):
                compare(x, p, sha(p), n)
            p.write_bytes(b"\0" * 16)
            with self.assertRaisesRegex(ValueError, "length"):
                compare(x, p, sha(p), n)


if __name__ == "__main__":
    unittest.main()
