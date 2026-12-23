"""Synthetic negative cases for the independent checker, with no extraction."""
import io
import stat
import unittest
import zipfile
import audit

def fixture(*pairs):
    stream = io.BytesIO()
    with zipfile.ZipFile(stream, "w") as z:
        for name,content in pairs:
            z.writestr(name,content)
    return stream.getvalue()

class Checks(unittest.TestCase):
    def test_round_trip(self):
        self.assertEqual(audit.members(fixture(("a/b",b"ok"))),{"a/b":b"ok"})

    def test_unsafe_paths(self):
        for name in ("../a","/root","X:/drive","aa\\b","a//b","a/./b","a/.. /b","a/．/b"):
            with self.subTest(name=name):
                self.assertRaises(ValueError,audit.members,fixture((name,b"x")))

    def test_cache_and_keys(self):
        for name in ("store.p12","a/.git/config","a/.blood/x","b/.env.local","a/id_rsa","mapping.txt"):
            with self.subTest(name=name):
                self.assertRaises(ValueError,audit.members,fixture((name,b"x")))

    def test_collision(self):
        for name in ("A","a/b"):
            self.assertRaises(ValueError,audit.members,fixture(("a",b"x"),(name,b"y")))

    def test_link(self):
        i = zipfile.ZipInfo("alias")
        i.external_attr = (stat.S_IFLNK | 0o777)<<16
        self.assertRaises(ValueError,audit.members,fixture((i,b"other")))

    def test_synthetic_markers(self):
        for data in (b"-----BEGIN "+b"PRIVATE KEY-----",b"ghp_"+b"x"*38,
                     b"api_key"+b"='synthetic-only'"):
            self.assertRaises(ValueError,audit.members,fixture(("test.txt",data)))

    def test_archived_source_digest(self):
        data = fixture(("sdk/shield/cli.py",b"changed"))
        self.assertRaises(ValueError,audit.source,data,{"demo":{"sources":{"cli.py":"0"*64}}})

    def test_bundle_hash(self):
        data = fixture(("SHA256SUMS",b"0"*64+b"  a"),("a",b"1"))
        self.assertRaises(ValueError,audit.archive,data,{},b"",{})

if __name__=="__main__":
    unittest.main()
