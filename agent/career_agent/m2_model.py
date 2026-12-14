"""Single-provider client. The API key is read only from an ignored local file."""
import json
import os
from pathlib import Path

import httpx

ENDPOINT = 'https://api.deepseek.com/chat/completions'
DEFAULT_KEY = Path(__file__).resolve().parents[2] / '.secrets' / 'deepseek-api-key.txt'
MODELS = frozenset({'deepseek-flash', 'deepseek-v4-pro'})

class ModelError(RuntimeError):
    def __init__(self, code: int, text: str):
        super().__init__(text)
        self.code = code

class DeepSeek:
    model_mode = 'deepseek'

    def __init__(self, key_file=None, transport=None):
        self.key_file = Path(key_file) if key_file is not None else Path(os.getenv('CAREER_DEEPSEEK_KEY_FILE') or DEFAULT_KEY)
        self.transport = transport
        self.model_id = os.getenv('CAREER_DEEPSEEK_MODEL', 'deepseek-flash')

    def __call__(self, step: str, system: str, payload: dict) -> dict:
        if self.model_id not in MODELS:
            raise ModelError(503, 'DeepSeek 模型配置不受支持')
        try:
            with self.key_file.open(encoding='utf-8-sig') as fp:
                key = fp.read(1025).strip()
        except (OSError, UnicodeError):
            key = ''
        if not key or len(key) > 1024 or not key.isascii() or any(ch.isspace() or ord(ch)<33 or ord(ch)>126 for ch in key):
            raise ModelError(503, '请在本机密钥文件配置有效 DeepSeek API Key；本次未发送资料。')
        try:
            with httpx.Client(timeout=httpx.Timeout(20, connect=6), trust_env=False, transport=self.transport) as client:
                response = client.post(ENDPOINT, headers={'Authorization':f'Bearer {key}'}, json={
                    'model':self.model_id, 'stream':False, 'thinking':{'type':'disabled'}, 'response_format':{'type':'json_object'},
                    'temperature':0.1, 'max_tokens':4096 if step=='assessment' else 2500 if step=='requirements' else 1600 if step.startswith('interview_review_') else 700,
                    'messages':[{'role':'system','content':system+' 返回一个 JSON 对象。'},
                                {'role':'user','content':json.dumps(payload,ensure_ascii=False)}],
                })
        except httpx.TimeoutException:
            raise ModelError(504,'DeepSeek 超时，未保存结果。') from None
        except httpx.RequestError:
            raise ModelError(502,'暂时无法连接 DeepSeek，未保存结果。') from None
        if response.status_code == 401:
            raise ModelError(502,'DeepSeek 拒绝当前密钥，请检查本机配置。')
        if response.status_code in (402, 429):
            raise ModelError(503,'DeepSeek 额度不足或限流，请检查余额、稍后再试。')
        if response.status_code != 200:
            raise ModelError(502,'DeepSeek 请求失败，未保存结果。')
        try:
            choice=response.json()['choices'][0]
            if choice['finish_reason'] != 'stop':
                raise ValueError('incomplete')
            value=json.loads(choice['message']['content'])
            if not isinstance(value,dict):
                raise ValueError('not an object')
            return value
        except (ValueError, TypeError, KeyError, IndexError):
            raise ModelError(502,'DeepSeek 返回空白或不完整 JSON，未保存结果。') from None
