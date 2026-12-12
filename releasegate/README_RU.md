# ReleaseGate

**Проверка новой версии бэкенда перед выпуском.** ReleaseGate запускает эталон и кандидата в отдельных окружениях, проверяет бизнес-правила по HTTP, PostgreSQL и Kafka, затем независимо сравнивает работу под нагрузкой.

[Скачать ReleaseGate 1.0.0](https://github.com/qa-automation-engineering/modelforge-qa/releases/tag/releasegate-v1.0.0) · [English](README.md) · [Протокол приёмки](VERIFICATION.md) · [Версии компонентов](components.lock.json)

## Что можно показать

| Профиль | Сценарий | Результат |
| --- | --- | --- |
| IncidentLab | Потеря ответа после фиксации банковского перевода и повтор операции. Проверка второго списания по проводкам и событиям | 26 сравнений: 6 успешных контролей и 20 ожидаемых обнаружений четырёх известных дефектов. Сокращённый сценарий с 8 шагами вместо 10 подтвердился в свежем окружении |
| OrderFlow | Создание и отмена заказа. Сверка суммы, доступной к возврату, с данными платёжного сервиса | 3 исправных сравнения прошли, 3 сравнения с заведомым дефектом заблокированы. Факты PostgreSQL и Kafka сохранены отдельно от ответа API |
| LoadTrace | Одинаковая нагрузка на реальный API списка заказов | Исправный контроль прошёл. Контрольная задержка подтверждена повтором: p99 вырос с 87,77 до 1 292,79 мс при бюджете 650 мс |

Все три профиля прошли из одной чистой установки ZIP. В браузере проверен путь от запуска до отчёта. Контрольные суммы перепроверены для 4 375 файлов доказательств. [Общий прогон](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48980583298) · [Чистая установка и Chromium](https://github.com/qa-automation-engineering/modelforge-qa/actions/runs/48979351667)

## Как устроен стенд

| Компонент | Роль |
| --- | --- |
| [ModelForge QA](https://github.com/qa-automation-engineering/modelforge-qa) | Генерирует сценарии из бизнес-моделей и формирует независимые проверки |
| [CausalQA](https://github.com/qa-automation-engineering/CausalQA) | Исполняет и сравнивает сценарии, проверяет правила, сокращает и воспроизводит контрпримеры |
| [IncidentLab](https://github.com/qa-automation-engineering/qa-incidentlab) | Даёт банковское приложение и эталонные распределённые дефекты |
| [OrderFlow](https://github.com/qa-automation-engineering/OrderFlow-API-Quality-Platform) | Даёт второе приложение с пятью Spring Boot-сервисами и полным жизненным циклом заказа |
| [LoadTrace QA](https://github.com/qa-automation-engineering/loadtrace-qa) | Запускает k6 и проверяет бюджеты задержки и ошибок |

ReleaseGate управляет изолированными окружениями, фиксирует версии, собирает отчёты и проверяет манифесты SHA-256. В приёмке исправные версии должны пройти, а версии с внесёнными дефектами — получить блокировку. Неполное исполнение отражается отдельным статусом.

## Как запустить

Нужны Java 21, Python 3.12+, Git, Maven, Docker Engine и Compose v2. Среда запуска — Linux или WSL2 с этими инструментами. Чистая установка проверена на Linux. При первой установке скачиваются закреплённые версии компонентов.

```sh
unzip ReleaseGate.zip
cd ReleaseGate
python3 bootstrap.py --install-dir ./local
python3 releasegate.py serve --install-dir ./local
```

Открой напечатанный локальный адрес, выбери профиль, запусти проверку и открой отчёт из истории.

```sh
python3 releasegate.py run --install-dir ./local --profile all --out ./acceptance
python3 releasegate.py verify --bundle ./acceptance
```

Полная матрица может занять десятки минут. Итог открывается в `acceptance/index.html`. Архив доказательств можно посмотреть без запуска Docker.

Версия 1.0 проверена на двух комплектных приложениях с синтетическими данными. Для другого сервиса нужен адаптер и разрешённое тестовое окружение. Точный порядок произвольных внутренних событий JVM, PostgreSQL и Kafka в этой версии не фиксируется.

[Подробная схема](README.md#architecture) · [Примечания к выпуску](RELEASE_NOTES.md) · [Лицензия MIT](LICENSE)
