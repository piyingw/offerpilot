import unittest
from career_agent.m2_gap import analyze
from career_agent.m2_schemas import Inputs, OutputRejected


def data():
    return Inputs.model_validate({"resumeFragments":[{"id":"R1","text":"熟悉 MySQL😀","source":"resume"}],
        "jdFragments":[{"id":"J1","text":"要求独立做过慢查询排查","source":"requirements"}]})


class GapTests(unittest.TestCase):
    def model(self, final, requirements=None):
        return lambda step, *_: (requirements if requirements is not None else {"requirements":[{"jdRef":"J1","requirement":"独立慢查询排查","importance":"required"}]}) if step == 'requirements' else final

    def test_partial_evidence_and_reference_preserved(self):
        answer={"assessments":[{"index":0,"resumeRefs":["R1"],"status":"partial","reason":"只写熟悉，没有实战","suggestion":"补充一次排查经历"}]}
        result=analyze(data(), self.model(answer))
        self.assertEqual(result[0].status,'partial')
        self.assertEqual(result[0].jdRef,'J1')
        self.assertEqual(result[0].resumeRefs,['R1'])

    def test_bad_coverage_and_references_rejected(self):
        base={"index":0,"resumeRefs":["R1"],"status":"supported","reason":"原因","suggestion":"建议"}
        for bad in ([],[{**base,"resumeRefs":["J1"]}],[{**base,"resumeRefs":[]}],[{**base,"status":"made_up"}],[{**base,"index":4}],[base,base]):
            with self.subTest(bad=bad), self.assertRaises(OutputRejected):
                analyze(data(),self.model({"assessments":bad}))
        with self.assertRaises(OutputRejected):
            analyze(data(),self.model({}, {"requirements":[{"jdRef":"R1","requirement":"坏引用","importance":"required"}]}))

    def test_provider_failure_propagates(self):
        def timeout(*_): raise TimeoutError('upstream')
        with self.assertRaises(TimeoutError): analyze(data(),timeout)
