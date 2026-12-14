import sqlite3
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Barrier
from time import monotonic, sleep

from langgraph.checkpoint.sqlite import SqliteSaver
from career_agent.m3_review import ReviewInput, ReviewEngine, DIMENSIONS, review_branch
from career_agent.m2_schemas import OutputRejected


INPUT = {'mode':'practice','answers':[{'number':1,'question':'如何诊断？','answer':'用 EXPLAIN 看执行计划。'}], 'jd':[]}


class ReviewTest(unittest.TestCase):
    def test_review_recovers_only_failed_branch_and_pauses_across_connections(self):
        with TemporaryDirectory() as folder:
            db = Path(folder)/'review.sqlite'
            graphid = 'review-fixture'
            cfg = {'configurable':{'thread_id':graphid}}
            calls = []
            barrier = Barrier(3, timeout=5)
            snapshot = ReviewInput.model_validate(INPUT)
            def first(branch):
                calls.append(branch)
                barrier.wait()
                if branch == 'technical':
                    with SqliteSaver.from_conn_string(str(db)) as observe:
                        deadline = monotonic()+8
                        while monotonic()<deadline:
                            cp = observe.get_tuple(cfg)
                            if {'coverage','expression'} <= {channel for _,channel,_ in cp.pending_writes}:
                                raise RuntimeError('once')
                            sleep(.02)
                    raise AssertionError('parallel writes missing')
                return review_branch(branch, snapshot, None)
            with ReviewEngine(db,graphid) as engine:
                failed = engine.run(snapshot, first)
                self.assertEqual(failed['state'],'recoverable')
                self.assertEqual(set(failed['done']),{'expression','coverage'})
            def resume(branch):
                calls.append(branch)
                return review_branch(branch,snapshot,None)
            with ReviewEngine(db,graphid) as engine:
                paused = engine.run(snapshot,resume)
                self.assertEqual(paused['state'],'awaiting_confirmation')
                self.assertEqual(set(paused['done']),set(DIMENSIONS))
            self.assertCountEqual(calls,['technical','technical','expression','coverage'])
            with ReviewEngine(db,graphid) as engine:
                self.assertEqual(engine.run(snapshot,resume),paused)
                self.assertEqual(engine.decide({'technical':'修改后的练习'} )['selected'],{'technical':'修改后的练习'})
            with ReviewEngine(db,graphid) as engine:
                self.assertEqual(engine.decide({'technical':'修改后的练习'})['state'],'completed')
                with self.assertRaises(ValueError): engine.decide({})

    def test_model_quotes_must_be_verbatim_from_frozen_answer(self):
        source = ReviewInput.model_validate({**INPUT,'mode':'deepseek','jd':[{'id':'J1','text':'独立排查慢查询'}]})
        with self.assertRaises(OutputRejected):
            review_branch('technical',source,lambda *_: {'summary':'有证据','evidence':[{'number':1,'quote':'我解决过生产问题','comment':'有实战'}]})
        result=review_branch('technical',source,lambda *_: {'summary':'本轮未验证生产经验','evidence':[{'number':1,'quote':'用 EXPLAIN','comment':'能说出工具'}]})
        self.assertEqual(result['evidence'][0]['quote'],'用 EXPLAIN')

    def test_skip_all_resumes_interrupt_and_is_not_missing_input(self):
        with TemporaryDirectory() as folder, ReviewEngine(Path(folder)/'review.sqlite','skip-test') as engine:
            snap=ReviewInput.model_validate(INPUT)
            self.assertEqual(engine.run(snap,lambda d:review_branch(d,snap,None))['state'],'awaiting_confirmation')
            outcome=engine.decide({})
            self.assertEqual(outcome['state'],'completed')
            self.assertEqual(outcome['selected'],{})

    def test_purge_removes_checkpoint_for_only_this_run(self):
        with TemporaryDirectory() as folder:
            path=Path(folder)/'review.sqlite'
            snap=ReviewInput.model_validate(INPUT)
            for run in ('remove','retain'):
                with ReviewEngine(path,run) as engine:
                    self.assertEqual(engine.run(snap,lambda d:review_branch(d,snap,None))['state'],'awaiting_confirmation')
            with ReviewEngine(path,'remove') as engine:
                engine.purge()
                self.assertEqual(engine.status()['state'],'not_started')
            with ReviewEngine(path,'retain') as engine:
                self.assertEqual(engine.status()['state'],'awaiting_confirmation')
