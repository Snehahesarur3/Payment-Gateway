-- Demo merchant for local testing only. Its webhooks go to the app's own /demo/webhooks receiver.
insert into merchants (id, name, api_key, webhook_url, webhook_secret)
values ('11111111-1111-1111-1111-111111111111',
        'Demo Store',
        'key_test_demo_123',
        'http://localhost:8080/demo/webhooks',
        'whsec_demo_123');
