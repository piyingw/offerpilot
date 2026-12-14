"""Optional integration-only failure probe. Never import from the production Agent."""
import json
import os
from pathlib import Path
from threading import Barrier, Lock
from time import monotonic, sleep

from m3_fixture_agent import app
from career_agent.main import review_evaluator
from career_agent.m3_review import review_branch

_write_lock = Lock()


def integration_evaluator():
    def configure(engine, snapshot):
        root = Path(os.environ['CAREER_M3_TEST_CONTROL'])
        arm = root / 'arm-review-fault'
        fail = arm.exists()
        if fail:
            arm.unlink()
        gate = Barrier(3,timeout=8) if fail else None
        def evaluate(dimension):
            with _write_lock, (root/'review-events.jsonl').open('a',encoding='utf8') as log:
                log.write(json.dumps({'run':engine.config['configurable']['thread_id'],'dimension':dimension,'pid':os.getpid()})+'\n')
            if gate is not None:
                gate.wait()
            if fail and dimension=='technical':
                deadline=monotonic()+12
                while monotonic()<deadline:
                    cp=engine.saver.get_tuple(engine.config)
                    if {'expression','coverage'} <= {channel for _,channel,_ in cp.pending_writes or []}:
                        (root/'review-fault-ready').write_text(str(os.getpid()),encoding='ascii')
                        # Local harness kills this process only after the two sibling writes are durable.
                        sleep(20)
                        raise RuntimeError('fixture waited for restart')
                    sleep(.04)
                raise RuntimeError('fixture did not observe sibling checkpoints')
            result=review_branch(dimension,snapshot,None)
            return {**result,'modelMode':'fixture','modelId':'m3-review-integration'}
        return evaluate, 'm3-review-integration'
    return configure


app.dependency_overrides[review_evaluator]=integration_evaluator
