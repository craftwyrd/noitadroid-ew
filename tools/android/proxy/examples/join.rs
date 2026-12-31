//! The library without the app, to test it on a PC:
//!   join <name> <room address> <Noita folder> <folder with save00> <data folder> <game port>
//! Prints the status whenever it changes. "prepare" and "leave" on the standard input do that.
use std::{io::BufRead, thread, time::Duration};

use ewproxy::session::{self, Config};

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [nickname, address, game, saves, data, port] = &args[..] else {
        panic!("6 arguments");
    };
    session::join(Config {
        nickname: nickname.clone(),
        address: address.clone(),
        game: game.into(),
        saves: saves.into(),
        data: data.into(),
        game_port: port.parse().unwrap(),
        language: "zh-CN".into(),
    });
    thread::spawn(|| {
        for line in std::io::stdin().lock().lines().map_while(Result::ok) {
            match line.trim() {
                "prepare" => println!("prepare: {:?}", session::prepare()),
                "leave" => session::leave(),
                _ => {}
            }
        }
    });
    let mut last = String::new();
    loop {
        let now = session::status();
        if now != last {
            println!("---\n{now}");
            last = now;
        }
        thread::sleep(Duration::from_millis(200));
    }
}
