"""Create the local-only Java -> Python authorization token without displaying it."""
import os
import secrets
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[1]
    path = Path(os.getenv('CAREER_AGENT_AUTH_FILE') or root / '.secrets/agent-internal-token.txt')
    path.parent.mkdir(parents=True, exist_ok=True)
    try:
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    except FileExistsError:
        print('Internal token file already exists; preserved.')
    else:
        with os.fdopen(fd, 'w', encoding='ascii') as stream:
            stream.write(secrets.token_urlsafe(32) + '\n')
        print('Internal token created. Never commit it.')


if __name__ == '__main__':
    main()
