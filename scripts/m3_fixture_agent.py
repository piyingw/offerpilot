"""Explicit offline M3 integration fixture; never use with real interview data."""
from threading import Lock

from m2_fixture_agent import SyntheticModel, app, model_client
from career_agent.m2_model import ModelError

_lock = Lock()
_failed_once = False


class InterviewFixture(SyntheticModel):
    model_id = 'synthetic-m3-smoke'

    def __call__(self, step, instruction, payload):
        global _failed_once
        if step != 'interview_question':
            return super().__call__(step, instruction, payload)
        if any('example.invalid' in str(r) for r in payload['recent']):
            raise AssertionError('fixture received unmasked synthetic address')
        if payload['recent'] and '合成超时' in str(payload['recent'][-1].get('answer')):
            with _lock:
                if not _failed_once:
                    _failed_once = True
                    raise ModelError(504, '测试替身：一次模拟超时；回答已保留。')
        if payload['allowFollowUp']:
            return {'kind':'follow_up','question':'测试追问：如何验证执行计划没有全表扫描？'}
        return {'kind':'main','question':f"测试题 {payload['nextNumber']}：你如何定位变慢的 SQL？"}


app.dependency_overrides[model_client] = InterviewFixture
