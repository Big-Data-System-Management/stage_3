const members = process.env.RS_MEMBERS.split(",").map((host, id) => ({ _id: id, host: host.trim() }));

try {
  rs.status();
  print("Replica set rs0 is already initiated");
} catch (error) {
  if (error.codeName !== "NotYetInitialized") {
    throw error;
  }
  rs.initiate({ _id: "rs0", members: members });
  print("Replica set rs0 initiated with " + members.map((m) => m.host).join(", "));
}

const deadline = Date.now() + 60000;
let primary;
while (!(primary = rs.status().members.find((m) => m.stateStr === "PRIMARY"))) {
  if (Date.now() > deadline) {
    throw new Error("Replica set rs0 has no primary after 60 s");
  }
  sleep(1000);
}
print("Primary: " + primary.name);
