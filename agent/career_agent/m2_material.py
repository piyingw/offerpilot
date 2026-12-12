from .m2_gap import ISOLATE
from .m2_schemas import Inputs, Kind, Selection, parse_result, verify_refs

SELECT = ISOLATE + '''按与岗位的相关程度选简历事实原句，不可改写，也不要选择联系方式或毕业设计之外的个人标识。只返回选中的简历 ID 和待用户补充的 JD 条款 ID，各最多六个，没有就空数组。不要产出候选人主张/正文。示例 JSON：{"resumeRefs":["R2"],"missingJdRefs":["J3"]}。'''

def choose(inputs: Inputs, kind: Kind, model) -> Selection:
    result = parse_result(Selection, model('material', SELECT, {'resumeFragments':[f.provider_fields() for f in inputs.resumeFragments],
                                                          'jdFragments':[f.provider_fields() for f in inputs.jdFragments], 'kind':kind}))
    verify_refs(result.resumeRefs, {x.id for x in inputs.resumeFragments})
    verify_refs(result.missingJdRefs, {x.id for x in inputs.jdFragments})
    return result
