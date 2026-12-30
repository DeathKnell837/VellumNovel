// Protocol Buffers, for the few plugins that ask for fetchProto. Loaded on first use.
import protobuf from 'protobufjs';
globalThis.__proto = source => protobuf.parse(source).root;
