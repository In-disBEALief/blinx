# blinx (Python tool)

Reference implementation of the BLInX protocol for generating test vectors and, in later
phases, simulating a sender/receiver on a PC. Standard library only for now.

Run from this directory (`tools/blinx`):

```
python -m blinx make-vectors          # regenerate ../../testvectors/protocol-v1.json
python -m blinx make-vectors --check  # verify the checked-in vectors are current
python -m unittest -v                 # run the tests
```
