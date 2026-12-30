"""Deterministic fixtures for a single invented title. No account data."""
from dataclasses import replace
from itertools import permutations
import unittest

from evidence import Access, Assessment, Player, Schema, Status, access, assess, set_id

S = Schema(Status.COMPLETE, ("Lab", "lab"), ("Extra",), True, 0)
P = Player(Status.COMPLETE, (("lab", True), ("Lab", True), ("Extra", False)))


class EvidenceTest(unittest.TestCase):
    def test_claims(self):
        for status in Status:
            for claims in ((), (Access.OWNED,), (Access.TEMPORARY,), (Access.UNKNOWN,),
                           (Access.OWNED, Access.TEMPORARY), (Access.OWNED,) * 2, ("owned",)):
                with self.subTest(status=status, claims=claims):
                    expected = Access.UNKNOWN
                    if status is Status.COMPLETE and claims in ((Access.OWNED,), (Access.TEMPORARY,)):
                        expected = claims[0] if type(claims[0]) is Access else Access.UNKNOWN
                    self.assertIs(access(status, claims), expected)

    def test_malformed_claims(self):
        for claims in (None, {}, [Access.OWNED], 0):
            with self.subTest(claims=claims):
                self.assertIs(access(Status.COMPLETE, claims), Access.UNKNOWN)

    def test_vector(self):
        for names in permutations(("é", "a", "A")):
            with self.subTest(names=names):
                self.assertEqual(set_id(names),
                                 "134185c30bb74492592b3f9c82fda860001ffac85f83164ffb76334be1800528")

    def test_distinct_sets(self):
        for left, right in ((("a", "bc"), ("ab", "c")), (("a",), ("A",)),
                            (("é",), ("e\u0301",)), (("x", "y"), ("x", "z"))):
            with self.subTest(left=left):
                self.assertNotEqual(set_id(left), set_id(right))

    def test_invalid_identifiers(self):
        for names in (("x", "x"), ("",), (" ",), (None,), ("\ud800",), "abc"):
            with self.subTest(names=names), self.assertRaises(ValueError):
                set_id(names)

    def test_known_dlc_included_even_without_ownership(self):
        key = set_id(("Extra", "Lab", "lab"))
        self.assertEqual(assess(S, P), Assessment(Status.COMPLETE, key, 2, 3))
        for value in (True, False):
            rows = tuple((name, value) for name, _ in reversed(P.rows))
            self.assertEqual(assess(S, Player(Status.COMPLETE, rows)),
                             Assessment(Status.COMPLETE, key, 3 if value else 0, 3))

    def test_missing_evidence(self):
        for status in Status:
            if status in (Status.COMPLETE, Status.EMPTY):
                continue
            with self.subTest(status=status):
                self.assertEqual(assess(replace(S, status=status), P), Assessment(status))
                self.assertEqual(assess(S, replace(P, status=status)), Assessment(status))
        for rows in ((), P.rows[:2]):
            with self.subTest(rows=rows):
                self.assertEqual(assess(S, replace(P, rows=rows)), Assessment(Status.PARTIAL))
        self.assertEqual(assess(replace(S, covers_all_dlc=False), P), Assessment(Status.PARTIAL))

    def test_empty(self):
        empty = Player(Status.EMPTY, ())
        self.assertEqual(assess(S, empty), Assessment(Status.EMPTY))
        self.assertEqual(assess(Schema(Status.COMPLETE, (), (), True, 0),
                                Player(Status.COMPLETE, ())), Assessment(Status.EMPTY))

    def test_freshness(self):
        for age, expected in ((-1, Status.CONTRADICTORY), (86399, Status.COMPLETE),
                              (86400, Status.STALE), (86401, Status.STALE)):
            with self.subTest(age=age):
                self.assertIs(assess(replace(S, age_seconds=age), P).status, expected)

    def test_contradictions(self):
        bad = Assessment(Status.CONTRADICTORY)
        for row in (P.rows[0], ("lab", False), ("other", True), ("Extra", 1), (), (None, False)):
            with self.subTest(row=row):
                self.assertEqual(assess(S, replace(P, rows=P.rows + (row,))), bad)
        self.assertEqual(assess(S, replace(P, rows=P.rows[:2] + (("Extra", 1),))), bad)
        self.assertEqual(assess(replace(S, dlc=("Lab",)), P), bad)
        self.assertEqual(assess(replace(S, status=Status.EMPTY), P), bad)
        self.assertEqual(assess(S, replace(P, status=Status.EMPTY)), bad)
