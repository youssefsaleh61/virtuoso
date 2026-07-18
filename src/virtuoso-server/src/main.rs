use std::net::UdpSocket;
use enigo::{Enigo, Mouse, Settings, Coordinate};
use regex::Regex;
use lazy_static::lazy_static;
use std::time::{Duration, Instant};

lazy_static! {
    // Regex to extract X, Y and Action from your custom logs
    static ref RE: Regex = Regex::new(r"Action:\s*(\d+).*?ButtonMask:\s*(\d+).*?X:\s*([\d\.]+)\s*\|\s*Y:\s*([\d\.]+)").unwrap();
}

fn main() -> std::io::Result<()> {
    // Initialize Enigo to simulate OS mouse/tablet movements
    let mut enigo = Enigo::new(&Settings::default()).unwrap();

    let socket = UdpSocket::bind("0.0.0.0:8080")?;
    println!("UDP server listening on 0.0.0.0:8080 and translating to cursor moves...");

    let mut buf = [0; 1024];
    let mut is_right_pressed = false; 

    let mut count = 0;
    let mut last_check = Instant::now();
    let report_interval = Duration::from_secs(1);

    loop {
        match socket.recv_from(&mut buf) {
            Ok((amt, _src)) => {
                if let Ok(message) = std::str::from_utf8(&buf[..amt]) {
                    // Parse the packet string
                    if let Some(caps) = RE.captures(message) {
                        let action: i32 = caps[1].parse().unwrap_or(0);
                        let button_mask: i32 = caps[2].parse().unwrap_or(0);
                        let x_raw: f32 = caps[3].parse().unwrap_or(0.0);
                        let y_raw: f32 = caps[4].parse().unwrap_or(0.0);
                        let x = ((x_raw - 200.0) * 3.0).clamp(0.0, 2560.0);
                        let y = ((y_raw - 200.0) * 3.0).clamp(0.0, 1440.0);

                        // 1. Move the cursor to the absolute coordinates
                        // (Cast f32 to i32 for pixel coordinates)
                        let _ = enigo.move_mouse(x as i32, y as i32, Coordinate::Abs);

                        // 2. Handle drawing/clicking state based on Action or Pressure
                        // You'll need to tweak these action IDs based on your app's specs.
                        // Usually Action 2 or similar means "Touch Down/Draw"
                        match action {
                            0 => { // Example: Touch Down / Start Drawing
                                let _ = enigo.button(enigo::Button::Left, enigo::Direction::Press);
                            }
                            2 => { // Example: Moving while touching (already handled by move_mouse)
                                // Keep drawing...
                            }
                            1 => { // Example: Touch Up / Lift Stylus
                                let _ = enigo.button(enigo::Button::Left, enigo::Direction::Release);
                            }
                            _ => {}
                        }
                       

                        // ... inside your event loop ...
                        match button_mask {
                            0 => {
                                if is_right_pressed {
                                    let _ = enigo.button(enigo::Button::Right, enigo::Direction::Release);
                                    is_right_pressed = false;
                                }
                            }
                            32 => {
                                if !is_right_pressed {
                                    let _ = enigo.button(enigo::Button::Right, enigo::Direction::Press);
                                    is_right_pressed = true;
                                }
                            }
                            _ => {}
                        }
                        count += 1;
                    }
                }
            }
            Err(e) => {
                eprintln!("Error receiving packet: {}", e);
            }
        }
        if last_check.elapsed() >= report_interval {
            println!("Loop speed: {} iterations/sec", count);
            
            // Reset the counter and the timer
            count = 0;
            last_check = Instant::now();
        }
    }
}