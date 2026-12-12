import unittest
from career_agent.m2_gap import analyze
from career_agent.m2_schemas import Inputs, OutputRejected


def data():
    return Inputs.model_validate({"resumeFragments":[{"id":"R1","text":"熟悉 MySQL😀","source":"resume"}],
        "jdFragments":[{"id":"J1","text":"要求独立做过慢查询排查；甲、乙、丙","source":"requirements"}]})


class GapTests(unittest.TestCase):
    def model(self, final, requirements=None):
        return lambda step, *_: (requirements if requirements is not None else {"requirements":[{"jdRef":"J1","requirement":"独立做过慢查询排查","importance":"required"}]}) if step == 'requirements' else final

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

    def test_only_known_bad_rows_become_pending(self):
        requirements={"requirements":[{"jdRef":"J1","requirement":"甲","importance":"required"},
                                      {"jdRef":"J1","requirement":"乙","importance":"preferred"},
                                      {"jdRef":"J1","requirement":"丙","importance":"unspecified"}]}
        good={"index":0,"resumeRefs":["R1"],"status":"partial","reason":"已有基础","suggestion":"补充实例"}
        invalid={**good,"index":1,"status":"not_found","reason":"不得照抄的坏结果"}
        result=analyze(data(),self.model({"assessments":[good,invalid]},requirements))
        self.assertEqual([x.status for x in result],['partial','pending','pending'])
        self.assertEqual([x.requirement for x in result],['甲','乙','丙'])
        self.assertEqual(result[1].resumeRefs,[])
        self.assertNotIn('不得照抄',result[1].reason)
        for index in (True,0,4):
            with self.subTest(index=index), self.assertRaises(OutputRejected):
                analyze(data(), self.model({"assessments":[good,{**invalid,"index":index}]},requirements))

    def test_existing_reference_does_not_ground_invented_clause(self):
        invented={"requirements":[{"jdRef":"J1","requirement":"持有 PMP 证书","importance":"required"}]}
        with self.assertRaisesRegex(OutputRejected, '无法对应到 JD 原文'):
            analyze(data(), self.model({},invented))

    def test_provider_failure_propagates(self):
        def timeout(*_): raise TimeoutError('upstream')
        with self.assertRaises(TimeoutError): analyze(data(),timeout)
