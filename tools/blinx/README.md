# blinx (Python tool)

PC-side reference implementation of the BLInX protocol (see `docs/PROTOCOL.md`): test vectors,
a looping QR sender and a decoder for images, videos or a webcam.

Run from this directory (`tools/blinx`). The protocol and tests need only the standard library;
`send` and `decode` need the extras:

```
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements.txt   # Windows; use .venv/bin/python elsewhere
```

## Commands

```
python -m blinx make-vectors          # regenerate ../../testvectors/protocol-v1.json
python -m blinx make-vectors --check  # verify the checked-in vectors are current
python -m unittest -v                 # run the tests

# Sender: loop a file or text as QR codes in a window
#   keys: space pause, ←/→ step while paused, +/- fps, q quit
.venv/Scripts/python -m blinx send --file photo.jpg --fps 5 --chunk 512 --ecc M
.venv/Scripts/python -m blinx send --text "hello from the PC"

# Decoder: images (file, comma-separated list or directory), a video file, or a webcam
.venv/Scripts/python -m blinx decode recording.mp4
.venv/Scripts/python -m blinx decode webcam:0
```

`decode` prints throughput stats and saves the result under `./received/`.
