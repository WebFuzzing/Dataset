# Seeds moto for arcane-dam-server. Runs as the healthcheck (the image's entrypoint is fixed), exits 0 once seeded.
# Same state as the drivers create; the client id/secret printed below are the ones in sut.csv.
import sys
import urllib.request

import boto3

ENDPOINT = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:5000"
REGION = "us-east-1"
USERS = [
    ("wfd-user-1", "wfd_user1@wfd.invalid", "Wfd-User-Pass1", "WfdUser1"),
    ("wfd-user-2", "wfd_user2@wfd.invalid", "Wfd-User-Pass2", "WfdUser2"),
]

kw = dict(endpoint_url=ENDPOINT, region_name=REGION, aws_access_key_id="test", aws_secret_access_key="test")
cognito = boto3.client("cognito-idp", **kw)
dynamo = boto3.client("dynamodb", **kw)

if cognito.list_user_pools(MaxResults=1)["UserPools"]:
    done = "users" in dynamo.list_tables()["TableNames"] and dynamo.get_item(
        TableName="users", Key={"id": {"S": USERS[-1][0]}}).get("Item")
    sys.exit(0 if done else 1)

# fixed seed, so the client id/secret given to the SUT are always the same (moto 5.1.4)
urllib.request.urlopen(urllib.request.Request(ENDPOINT + "/moto-api/seed?a=42", method="POST"))

pool = cognito.create_user_pool(PoolName="arcane")["UserPool"]["Id"]
client = cognito.create_user_pool_client(UserPoolId=pool, ClientName="arcane", GenerateSecret=True,
                                         ExplicitAuthFlows=["ALLOW_USER_PASSWORD_AUTH", "ALLOW_REFRESH_TOKEN_AUTH"])
print(client["UserPoolClient"]["ClientId"], client["UserPoolClient"]["ClientSecret"])

boto3.client("s3", **kw).create_bucket(Bucket="arcane-bucket")
for table, key in (("asset", "asset_id"), ("team", "id"), ("users", "id")):
    dynamo.create_table(TableName=table, BillingMode="PAY_PER_REQUEST",
                        AttributeDefinitions=[{"AttributeName": key, "AttributeType": "S"}],
                        KeySchema=[{"AttributeName": key, "KeyType": "HASH"}])

for user_id, email, password, name in USERS:
    cognito.admin_create_user(UserPoolId=pool, Username=email, MessageAction="SUPPRESS",
                              UserAttributes=[{"Name": "email", "Value": email}])
    cognito.admin_set_user_password(UserPoolId=pool, Username=email, Password=password, Permanent=True)
    dynamo.put_item(TableName="users", Item={
        "id": {"S": user_id}, "username": {"S": email}, "email": {"S": email},
        "first_name": {"S": name}, "last_name": {"S": "Wfd"}, "role": {"S": "user"},
        "is_enabled": {"BOOL": True}})
