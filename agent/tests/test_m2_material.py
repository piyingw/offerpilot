import unittest
from career_agent.m2_material import choose
from career_agent.m2_schemas import OutputRejected
from test_m2_gap import data


class MaterialTests(unittest.TestCase):
    def test_selection_contains_only_verified_lookups(self):
        raw={'resumeRefs':['R1'],'missingJdRefs':['J1']}
        self.assertEqual(choose(data(),'resume_bullets',lambda *_:raw).resumeRefs,['R1'])
        for invalid in ({**raw,'resumeRefs':['J1']},{**raw,'resumeRefs':['R9']},{**raw,'resumeRefs':['R1','R1']},{**raw,'claims':'主导并提高30%'}):
            with self.subTest(invalid=invalid),self.assertRaises(OutputRejected): choose(data(),'cover_letter',lambda *_:invalid)
